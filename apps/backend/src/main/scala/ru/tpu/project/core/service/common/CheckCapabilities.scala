package ru.tpu.project.core.service.common

import cats.data.EitherT
import cats.effect.Sync
import cats.syntax.all.*

import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability

trait CheckCapabilities[F[_]]:
  def find(userId: UserId): EitherT[F, AppError, Set[UserCapability]]
  def isSubset(userId: UserId, targetCapabilities: Set[UserCapability]): EitherT[F, AppError, Boolean]
  def subsetOrError(userId: UserId, targetCapabilities: Set[UserCapability]): EitherT[F, AppError, Unit]

object CheckCapabilities:
  def impl[F[_]: Sync](userRepo: UserRepository[F]): CheckCapabilities[F] = new CheckCapabilities[F]:
    inline override def find(userId: UserId): EitherT[F, AppError, Set[UserCapability]] =
      userRepo.findCapabilities(userId).leftWiden[AppError]
    inline override def isSubset(userId: UserId, targetCapabilities: Set[UserCapability]): EitherT[F, AppError, Boolean] =
      find(userId).map(caps => targetCapabilities.subsetOf(caps))
    inline override def subsetOrError(userId: UserId, targetCapabilities: Set[UserCapability]): EitherT[F, AppError, Unit] =
      isSubset(userId, targetCapabilities).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))
