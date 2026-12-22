package ru.tpu.project.core.service.user

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdateMessengers
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdateMeta
import ru.tpu.project.core.service.common.CheckCapabilities

trait UserService[F[_]]:
  def findUsersCards(query: Option[String], offset: Int, limit: Int): EitherT[F, AppError, FindUserCardResponse]
  def getUserProfile(userId: UserId): EitherT[F, AppError, UserResponse]
  def updateProfileMeta(userId: UserId, updateReq: UpdateProfileMetaRequest): EitherT[F, AppError, Unit]
  def updateProfilePicture(userId: UserId, profilePicture: Option[Link]): EitherT[F, AppError, Unit]
  def assignRole(adminId: UserId, role: Role): EitherT[F, AppError, Unit]
  def revokeRole(adminId: UserId, targetId: UserId, Role: RoleObject): EitherT[F, AppError, Unit]

object UserService:
  def impl[F[_]: Sync](userRepo: UserRepository[F], checkCapabilities: CheckCapabilities[F]): UserService[F] =
    new UserService[F]:

      private def ensureUserExists(userId: UserId): EitherT[F, AppError, User] =
        for {
          userOpt <- userRepo.find(userId).leftWiden[AppError]
          user <- EitherT.fromOption[F](
            userOpt,
            RepositoryError.NotFound("USER_NOT_FOUND", "User not found"): AppError
          )
        } yield user

      override def getUserProfile(userId: UserId): EitherT[F, AppError, UserResponse] =
        for {
          user <- ensureUserExists(userId)
        } yield UserResponse.fromUser(user)

      override def findUsersCards(
        query: Option[String],
        offset: Int,
        limit: Int
      ): EitherT[F, AppError, FindUserCardResponse] =
        userRepo
          .find(query.getOrElse(""), offset, limit)
          .leftWiden[AppError]
          .map(u =>
            FindUserCardResponse(
              u.users.map(UserCard.fromUser),
              u.total,
              u.offset,
              u.limit
            )
          )

      override def updateProfileMeta(userId: UserId, updateReq: UpdateProfileMetaRequest): EitherT[F, AppError, Unit] =
        for {
          _ <- ensureUserExists(userId)
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanUpdateProfileDescription))
          _ <- EitherT.cond[F](
            !updateReq.messengers.exists(_.element.isDefined),
            (),
            ValidationError.Invalid(
              "ELEMENT_READONLY",
              "The Element handle is generated automatically from the email and cannot be set manually"
            ): AppError
          )

          updateDto = DtoUserUpdate(
            userID = userId,
            email = None,
            meta = Some(DtoUserUpdateMeta(
              bio = updateReq.bio,
              skillIds = updateReq.skills,
              messengers = updateReq.messengers.map(m =>
                DtoUserUpdateMessengers(
                  telegram = m.telegram,
                  vk = m.vk,
                  element = m.element
                )
              ),
              portfolioLink = updateReq.portfolioLink,
              interests = updateReq.interests,
            ))
          )

          _ <- userRepo.createOrUpdate(updateDto).leftWiden[AppError]
        } yield ()

      override def updateProfilePicture(
        userId: UserId,
        profilePicture: Option[Link]
      ): EitherT[F, AppError, Unit] =
        for {
          _ <- ensureUserExists(userId)
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanUpdateProfileDescription))
          _ <- userRepo.setCustomProfilePicture(userId, profilePicture.map(p => LimitedString.unsafe[0, 2047](p.value))).leftWiden[AppError]
        } yield ()

      override def assignRole(adminId: UserId, role: Role): EitherT[F, AppError, Unit] =
        for {
          _ <- EitherT.cond[F](
            !role.typeMeta.managedAutomatically,
            (),
            ValidationError.Invalid("AUTO_MANAGED", s"Role '${role.typeMeta.name}' is managed automatically by the system and cannot be set manually"): AppError
          )
          _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanManageRoles))
          _ <- ensureUserExists(role.userId)
          _ <- userRepo.createOrUpdateRole(role).leftWiden[AppError]
        } yield ()

      override def revokeRole(adminId: UserId, targetId: UserId, role: RoleObject): EitherT[F, AppError, Unit] =
        for {
          _ <- EitherT.cond[F](
            !role.managedAutomatically,
            (),
            ValidationError.Invalid("AUTO_MANAGED", s"Role '${role.name}' is managed automatically by the system and cannot be set manually"): AppError
          )
          _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanManageRoles))
          _ <- ensureUserExists(targetId)
          _ <- EitherT.cond[F](
            !(adminId == targetId && role == Admin),
            (),
            ValidationError.Invalid("ADMIN_SUICIDE", "You cannot revoke your own administrator capabilities"): AppError
          )

          _ <- userRepo.deleteRole(targetId, role).leftWiden[AppError]

        } yield ()
