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
import ru.tpu.project.core.algebra.repository.user.RoleChange
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.SecurityError.NotValid
import ru.tpu.project.core.domain.session.*
import ru.tpu.project.core.domain.uniapi.oauth.*
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.student.*
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate

trait AuthService[F[_]]:
  def login(
    code: String,
    codeVerifier: String,
    redirectUri: Option[String],
    gatewayUser: Option[UserId]
  ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)]
  def logout(refreshToken: SessionRefreshToken, gatewayUser: Option[UserId]): EitherT[F, AppError, Unit]
  def refresh(
    refreshToken: SessionRefreshToken,
    gatewayUser: Option[UserId]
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
      private def checkOwner(gatewayUser: Option[UserId], owner: UserId): EitherT[F, AppError, Unit] =
        EitherT.cond[F](gatewayUser.forall(_ == owner), (), NotValid("GATEWAY_IDENTITY", "Sign in with the same TPU account"): AppError)

      override def login(
        code: String,
        codeVerifier: String,
        redirectUri: Option[String],
        gatewayUser: Option[UserId]
      ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)] = for {
        shortTermSession <- uniApi
          .login(code, codeVerifier, redirectUri)
        userData <- uniApi.getUserData(shortTermSession)
        _ <- checkOwner(gatewayUser, userData.userId)
        studentData <- uniApi.getStudentData(shortTermSession)
        user <- userRepo.find(userData.userId).leftMap(identity)
        _ <- user match
          case Some(u) =>
            userRepo.createOrUpdate(DtoUserUpdate.fromApiUserData(userData)) >>
              (if !studentData.isEmpty then
                 userRepo
                   .createOrUpdateRole(
                     Student.fromApiStudentData(u.userId, studentData.get),
                     RoleChange.Login(userData.userId)
                   )
                   .leftMap(identity)
               else if u.roles.exists(_.isInstanceOf[Student])
               then userRepo.deleteRole(u.userId, Student, RoleChange.Login(u.userId)).leftMap(identity)
               else EitherT.pure(0))
          case None =>
            userRepo
              .createOrUpdate(DtoUserUpdate.fromApiUserData(userData))
              .leftMap(identity) >>
              userRepo.createOrUpdateRole(Default(userData.userId), RoleChange.Login(userData.userId)) >>
              (if !studentData.isEmpty then
                 userRepo
                   .createOrUpdateRole(
                     Student
                       .fromApiStudentData(userData.userId, studentData.get),
                     RoleChange.Login(userData.userId)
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

      private def revoke(refreshToken: SessionRefreshToken, gatewayUser: Option[UserId]): EitherT[F, AppError, Session] = for {
        maybeSession <- sessionRepo.findAndRevoke(SessionRefreshTokenHash(refreshToken), gatewayUser)
        session <- EitherT.fromOption(
          maybeSession,
          NotValid("SESSION_NOT_FOUND", "The provided refresh token is invalid or unrecognized"): AppError
        )
        _ <- checkOwner(gatewayUser, session.userId)
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        _ <- EitherT
          .cond[F](session.expiresAt.compareTo(now) > 0, (), NotValid("SESSION_EXPIRED", "The session has expired and can no longer be used"): AppError)
      } yield session

      override def logout(refreshToken: SessionRefreshToken, gatewayUser: Option[UserId]): EitherT[F, AppError, Unit] =
        revoke(refreshToken, gatewayUser).void

      override def refresh(
        refreshToken: SessionRefreshToken,
        gatewayUser: Option[UserId]
      ): EitherT[F, AppError, (SessionAccessToken, SessionRefreshToken)] = for {
        session <- revoke(refreshToken, gatewayUser)
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        access <- EitherT.liftF(tokensBuilder.buildAccessToken(session.userId))
        refresh = tokensBuilder.buildRefreshToken
        newSession = Session.create(session.userId, refresh, now)
        _ <- sessionRepo.create(newSession).leftMap(identity).leftWiden[AppError]
      } yield (access, refresh)
