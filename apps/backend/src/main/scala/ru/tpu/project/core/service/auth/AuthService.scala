package ru.tpu.project.core.service.auth

import cats.data.EitherT
import cats.effect.Clock
import cats.effect.Sync
import cats.syntax.all.*

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.algebra.repository.session.SessionRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.SecurityError.NotValid
import ru.tpu.project.core.domain.session.*
import ru.tpu.project.core.domain.uniapi.oauth.*
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.student.*
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate

trait AuthService[F[_]]:
  def login(
    code: String,
    codeVerifier: String,
    redirectUri: Option[String]
  ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)]
  def logout(refreshToken: SessionRefreshToken): EitherT[F, AppError, Unit]
  def refresh(
    refreshToken: SessionRefreshToken
  ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)]

object AuthService:
  def impl[F[_]: Sync](
    tokensBuilder: TokensBuilder[F],
    uniApi: UniversityApi[F],
    userRepo: UserRepository[F],
    sessionRepo: SessionRepository[F],
    oauthSessionRepo: OauthSessionRepository[F],
    tokenEncryptor: TokenEncryptor
  )(using Hasher
  ): AuthService[F] =
    new AuthService[F]:
      override def login(
        code: String,
        codeVerifier: String,
        redirectUri: Option[String]
      ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)] = for {
        shortTermSession <- uniApi
          .login(code, codeVerifier, redirectUri)
        now <- EitherT.liftF(Clock[F].realTimeInstant)

        userData <- uniApi.getUserData(shortTermSession)
        studentData <- uniApi.getStudentData(shortTermSession)
        user <- userRepo.find(userData.userId).leftMap(identity)
        _ <- user match
          case Some(u) =>
            userRepo.createOrUpdate(DtoUserUpdate.fromApiUserData(userData)) >>
              (if !studentData.isEmpty then
                 userRepo
                   .createOrUpdateRole(
                     Student.fromApiStudentData(u.userId, studentData.get)
                   )
                   .leftMap(identity)
               else if u.roles.exists(_.isInstanceOf[Student])
               then userRepo.deleteRole(u.roles.find(_.isInstanceOf[Student]).get).leftMap(identity)
               else EitherT.pure(0))
          case None =>
            userRepo
              .createOrUpdate(DtoUserUpdate.fromApiUserData(userData))
              .leftMap(identity) >>
              userRepo.createOrUpdateRole(Default(userData.userId)) >>
              (if !studentData.isEmpty then
                 userRepo
                   .createOrUpdateRole(
                     Student
                       .fromApiStudentData(userData.userId, studentData.get)
                   )
                   .leftMap(identity)
               else EitherT.pure(0))

        accessToken <- EitherT.liftF(
          tokensBuilder.buildAccessToken(userData.userId)
        )
        refreshToken = tokensBuilder.buildRefreshToken
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        session = Session.create(userData.userId, refreshToken, now)

        _ <- sessionRepo.create(session).leftMap(identity)

        longTermSession = OauthLongTermSession.fromShortTerm(shortTermSession, userData.userId)(tokenEncryptor)
        _ <- oauthSessionRepo.create(longTermSession).leftMap(identity).leftWiden[AppError]
      } yield (accessToken, refreshToken)

      override def logout(
        refreshToken: SessionRefreshToken
      ): EitherT[F, AppError, Unit] = for {
        maybeSession <- sessionRepo.findAndRevoke(
          SessionRefreshTokenHash(refreshToken)
        )
        session <- EitherT.fromOption(
          maybeSession,
          NotValid("SESSION_NOT_FOUND", "The provided refresh token is invalid or unrecognized"): AppError
        )
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        _ <- EitherT
          .cond[F](session.expiresAt.compareTo(now) > 0, (), NotValid("SESSION_EXPIRED", "The session has expired and can no longer be used"): AppError)
      } yield ()

      override def refresh(
        refreshToken: SessionRefreshToken
      ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)] = for {
        maybeSession <- sessionRepo.findAndRevoke(
          SessionRefreshTokenHash(refreshToken)
        )
        session <- EitherT.fromOption(
          maybeSession,
          NotValid("SESSION_NOT_FOUND", "The provided refresh token is invalid or unrecognized"): AppError
        )
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        _ <- EitherT
          .cond[F](session.expiresAt.compareTo(now) > 0, (), NotValid("SESSION_EXPIRED", "The session has expired and can no longer be used"): AppError)
        access <- EitherT.liftF(tokensBuilder.buildAccessToken(session.userId))
        refresh = tokensBuilder.buildRefreshToken
        newSession = Session.create(session.userId, refresh, now)
        _ <- sessionRepo.create(newSession).leftMap(identity).leftWiden[AppError]
      } yield (access, refresh)
