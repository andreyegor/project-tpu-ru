package ru.tpu.project.core.service.platform

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

trait PlatformService[F[_]]:
  def findPlatforms(category: Option[PlatformCategory]): EitherT[F, AppError, List[PlatformCategoryWithPlatformsResponse]]
  def findPlatform(id: PlatformId): EitherT[F, AppError, Platform]
  def createPlatform(adminId: UserId, payload: CreatePlatformRequest): EitherT[F, AppError, CreatePlatformResponse]
  def updatePlatform(adminId: UserId, payload: UpdatePlatformRequest): EitherT[F, AppError, Unit]
  def deletePlatform(adminId: UserId, platformId: PlatformId): EitherT[F, AppError, Unit]

object PlatformService:
  def impl[F[_]: Sync](
    platformRepo: PlatformRepository[F],
    checkCapabilities: CheckCapabilities[F]
  ): PlatformService[F] = new PlatformService[F]:

    override def findPlatforms(category: Option[PlatformCategory]): EitherT[F, AppError, List[PlatformCategoryWithPlatformsResponse]] =
      category match
        case Some(cat) =>
          platformRepo.findByCategory(cat).leftWiden[AppError].map { platforms =>
            List(PlatformCategoryWithPlatformsResponse(cat, platforms))
          }
        case None =>
          for {
            platforms <- platformRepo.findAll.leftWiden[AppError]
            byCategory = platforms.groupBy(_.category)
          } yield
            PlatformCategory.values.toList.map { c =>
              PlatformCategoryWithPlatformsResponse(
                category = c,
                platforms = byCategory.getOrElse(c, Nil)
              )
            }

    override def findPlatform(id: PlatformId): EitherT[F, AppError, Platform] =
      for {
        platformOpt <- platformRepo.findById(id).leftWiden[AppError]
        platform <- EitherT.fromOption[F](
          platformOpt,
          RepositoryError.NotFound("PLATFORM_NOT_FOUND", "Platform not found"): AppError
        )
      } yield platform

    override def createPlatform(adminId: UserId, payload: CreatePlatformRequest): EitherT[F, AppError, CreatePlatformResponse] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditPlatforms))
        newPlatform = Platform(PlatformId.random, SafeString.trust(payload.name), payload.category)
        _ <- platformRepo.create(newPlatform).leftWiden[AppError]
      } yield CreatePlatformResponse.fromPlatform(newPlatform)

    override def updatePlatform(adminId: UserId, payload: UpdatePlatformRequest): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditPlatforms))
        _ <- platformRepo.update(payload.toPlatform).leftWiden[AppError]
      } yield ()

    override def deletePlatform(adminId: UserId, platformId: PlatformId): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditPlatforms))
        _ <- platformRepo.delete(platformId).leftWiden[AppError]
      } yield ()
