package ru.tpu.project.core.service.projectRoleType

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.projectRoleType.ProjectRoleTypeRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

trait ProjectRoleTypeService[F[_]]:
  def createRoleType(adminId: UserId, payload: CreateProjectRoleTypeRequest): EitherT[F, AppError, CreateProjectRoleTypeResponse]
  def findAll(): EitherT[F, AppError, List[ProjectRoleType]]
  def updateRoleType(adminId: UserId, req: UpdateProjectRoleTypeRequest): EitherT[F, AppError, Unit]
  def deleteRoleType(adminId: UserId, id: ProjectRoleTypeId): EitherT[F, AppError, Unit]

object ProjectRoleTypeService:
  def impl[F[_]: Sync](
    roleTypeRepo: ProjectRoleTypeRepository[F],
    checkCaps: CheckCapabilities[F]
  ): ProjectRoleTypeService[F] = new ProjectRoleTypeService[F]:

    override def createRoleType(adminId: UserId, payload: CreateProjectRoleTypeRequest): EitherT[F, AppError, CreateProjectRoleTypeResponse] =
      for {
        _ <- checkCaps.subsetOrError(adminId, Set(UserCapability.CanManageProjectRoleTypes))
        newId = ProjectRoleTypeId.random
        newRoleType = ProjectRoleType(newId, SafeString.trust(payload.name))
        created <- roleTypeRepo.create(newRoleType).leftWiden[AppError]
      } yield CreateProjectRoleTypeResponse(created.id)

    override def findAll(): EitherT[F, AppError, List[ProjectRoleType]] =
      roleTypeRepo.findAll().leftWiden[AppError]

    override def updateRoleType(adminId: UserId, req: UpdateProjectRoleTypeRequest): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCaps.subsetOrError(adminId, Set(UserCapability.CanManageProjectRoleTypes))
        updatedRoleType = ProjectRoleType(req.id, SafeString.trust(req.name))
        _ <- roleTypeRepo.update(updatedRoleType).leftWiden[AppError]
      } yield ()

    override def deleteRoleType(adminId: UserId, id: ProjectRoleTypeId): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCaps.subsetOrError(adminId, Set(UserCapability.CanManageProjectRoleTypes))
        _ <- roleTypeRepo.delete(id).leftWiden[AppError]
      } yield ()
