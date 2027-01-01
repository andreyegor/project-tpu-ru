package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.Async
import cats.effect.Clock
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import java.time.Instant

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.algebra.repository.session.SessionRepository
import ru.tpu.project.core.algebra.repository.user.RoleChange
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate

object UpdateUserDataJob:
  def run[F[_]: Async: Clock](
    oauthSessionRepo: OauthSessionRepository[F],
    userRepo: UserRepository[F],
    sessionRepo: SessionRepository[F],
    uniApiClient: UniversityApi[F],
    tokenEncryptor: TokenEncryptor
  )(using logger: Logger[F]
  ): F[Unit] =
    for {
      now <- Clock[F].realTimeInstant
      _ <- runJob[F](oauthSessionRepo, userRepo, sessionRepo, uniApiClient, tokenEncryptor, now)
    } yield ()

  private def runJob[F[_]: Async](
    oauthSessionRepo: OauthSessionRepository[F],
    userRepo: UserRepository[F],
    sessionRepo: SessionRepository[F],
    uniApiClient: UniversityApi[F],
    tokenEncryptor: TokenEncryptor,
    now: Instant
  )(using logger: Logger[F]
  ): F[Unit] =
    for {
      sessions <- oauthSessionRepo.findNewestOlderThanAndRevoke(5, now).value.map(_.getOrElse(List.empty))
      _ <- sessions.traverse { case (userId, session) =>
        processUserSession[F](
          userId,
          session,
          userRepo,
          sessionRepo,
          uniApiClient,
          oauthSessionRepo,
          tokenEncryptor
        )
      }
    } yield ()

  private def processUserSession[F[_]: Async](
    userId: ru.tpu.project.core.domain.user.UserId,
    session: OauthLongTermSession,
    userRepo: UserRepository[F],
    sessionRepo: SessionRepository[F],
    uniApiClient: UniversityApi[F],
    oauthSessionRepo: OauthSessionRepository[F],
    tokenEncryptor: TokenEncryptor
  )(using logger: Logger[F]
  ): F[Unit] =
    val update = for {
      shortTermSession <- uniApiClient.refresh(session).leftWiden[AppError]

      apiUserData <- uniApiClient.getUserData(shortTermSession).leftWiden[AppError]
      apiStudentData <- uniApiClient.getStudentData(shortTermSession).leftWiden[AppError]

      _ <- userRepo.createOrUpdate(
        DtoUserUpdate.fromApiUserData(apiUserData)
      ).leftWiden[AppError]

      _ <- apiStudentData match
        case Some(studentData) =>
          val studentRole = Student.fromApiStudentData(userId, studentData)
          userRepo.createOrUpdateRole(studentRole, RoleChange.ProfileSync).leftWiden[AppError]
        case None =>
          userRepo.deleteRole(userId, Student, RoleChange.ProfileSync).leftWiden[AppError]

      newLongTermSession = OauthLongTermSession.fromShortTerm(shortTermSession, userId)(tokenEncryptor)
      _ <- oauthSessionRepo.create(newLongTermSession).leftWiden[AppError]
    } yield ()

    update.value.flatMap:
      case Right(_) =>
        logger.info(s"Successfully updated user data for user $userId")
      case Left(error: ClientError) =>
        logger.error(error)(s"Error updating user data for user $userId, revoking all sessions") >>
          sessionRepo.revokeAll(userId).value.void
      case Left(error) =>
        logger.error(error)(s"Transient error updating user data for user $userId, skipping")
