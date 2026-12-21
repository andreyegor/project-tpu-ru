package ru.tpu.project.core.service.settings

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*

import ru.tpu.project.core.algebra.repository.settings.SettingsRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.settings.ModerationMode
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability

trait SettingsService[F[_]]:
  def getModerationMode: EitherT[F, AppError, ModerationMode]
  def setModerationMode(adminId: UserId, mode: ModerationMode): EitherT[F, AppError, Unit]

object SettingsService:
  def impl[F[_]: Async](
    settingsRepo: SettingsRepository[F],
    userRepo: UserRepository[F]
  ): SettingsService[F] = new SettingsService[F]:

    override def getModerationMode: EitherT[F, AppError, ModerationMode] =
      settingsRepo.getModerationMode.leftMap(identity)

    override def setModerationMode(adminId: UserId, mode: ModerationMode): EitherT[F, AppError, Unit] =
      for {
        user <- userRepo.find(adminId).leftMap(identity).subflatMap:
          case Some(u) => Right(u)
          case None => Left(RepositoryError.NotFound("USER_NOT_FOUND", "User not found"))
        _ <- EitherT.cond[F](
          user.capabilities.contains(UserCapability.CanManageSystemSettings),
          (),
          AccessError.Forbidden("INSUFFICIENT_CAPABILITY", "Requires CanManageSystemSettings capability")
        )
        _ <- settingsRepo.setModerationMode(mode).leftMap(identity).leftWiden[AppError]
      } yield ()
