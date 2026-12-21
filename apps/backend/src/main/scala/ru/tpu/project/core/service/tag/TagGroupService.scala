package ru.tpu.project.core.service.tag

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.tag.TagGroupRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.TagGroup
import ru.tpu.project.core.domain.project.tag.TagGroupId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

trait TagGroupService[F[_]]:
  def findGroups: EitherT[F, AppError, List[TagGroup]]
  def findGroup(id: TagGroupId): EitherT[F, AppError, TagGroup]
  def createGroup(adminId: UserId, payload: CreateTagGroupRequest): EitherT[F, AppError, CreateTagGroupResponse]
  def updateGroup(adminId: UserId, payload: UpdateTagGroupRequest): EitherT[F, AppError, Unit]
  def deleteGroup(adminId: UserId, groupId: TagGroupId): EitherT[F, AppError, Unit]

object TagGroupService:
  def impl[F[_]: Sync](
    tagGroupRepo: TagGroupRepository[F],
    checkCapabilities: CheckCapabilities[F]
  ): TagGroupService[F] = new TagGroupService[F]:

    override def findGroups: EitherT[F, AppError, List[TagGroup]] =
      tagGroupRepo.findAll.leftWiden[AppError]

    override def findGroup(id: TagGroupId): EitherT[F, AppError, TagGroup] =
      for {
        groupOpt <- tagGroupRepo.findById(id).leftWiden[AppError]
        group <- EitherT.fromOption[F](
          groupOpt,
          RepositoryError.NotFound("TAG_GROUP_NOT_FOUND", "Tag group not found"): AppError
        )
      } yield group

    override def createGroup(adminId: UserId, payload: CreateTagGroupRequest): EitherT[F, AppError, CreateTagGroupResponse] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditTags))
        newId = TagGroupId.random
        newGroup = TagGroup(newId, SafeString.trust(payload.groupName))
        _ <- tagGroupRepo.create(newGroup).leftWiden[AppError]
      } yield CreateTagGroupResponse(newId)

    override def updateGroup(adminId: UserId, payload: UpdateTagGroupRequest): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditTags))
        _ <- tagGroupRepo.update(TagGroup(payload.groupId, SafeString.trust(payload.groupName))).leftWiden[AppError]
      } yield ()

    override def deleteGroup(adminId: UserId, groupId: TagGroupId): EitherT[F, AppError, Unit] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanEditTags))
        _ <- tagGroupRepo.delete(groupId).leftWiden[AppError]
      } yield ()
