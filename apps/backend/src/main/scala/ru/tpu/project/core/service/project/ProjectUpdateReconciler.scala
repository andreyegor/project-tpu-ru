package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import cats.syntax.all.*

import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.partner.CustomerRef
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.project.usecase.dto.RoleUpdateData

object ProjectUpdateReconciler:

  def validateCustomer[F[_]: Async](repo: ProjectRepository[F], customer: CustomerRef): EitherT[F, AppError, Unit] =
    repo.customerExists(customer).leftWiden[AppError].ensure(
      ValidationError.Invalid("UNKNOWN_CUSTOMER", "Заказчик не найден")
    )(identity).void

  def validatePlatformLinks[F[_]: Async](
    platformRepo: PlatformRepository[F],
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink]
  ): EitherT[F, AppError, Unit] =
    val fields: List[(PlatformCategory, List[ProjectPlatformLink])] = List(
      PlatformCategory.Repository -> repository,
      PlatformCategory.TaskTracker -> taskTracker,
      PlatformCategory.OtherPlatforms -> otherPlatforms
    )

    val emptyFields = List(
      PlatformCategory.Repository -> repository,
      PlatformCategory.TaskTracker -> taskTracker
    ).collect { case (category, links) if links.isEmpty => category }
    val duplicateFields = fields.collect:
      case (category, links) if links.map(_.platformId.value).distinct.size != links.size => category

    for {
      _ <- EitherT.cond[F](
        emptyFields.isEmpty,
        (),
        ValidationError.Invalid(
          "PLATFORM_LINKS_REQUIRED",
          s"В каждом из полей repository и taskTracker должна быть указана хотя бы одна платформа. Пустые поля: ${emptyFields.mkString(", ")}"
        ): AppError
      )
      _ <- EitherT.cond[F](
        duplicateFields.isEmpty,
        (),
        ValidationError.Invalid(
          "DUPLICATE_PLATFORM",
          s"В поле нельзя указывать одну и ту же платформу дважды. Поля с дубликатами: ${duplicateFields.mkString(", ")}"
        ): AppError
      )
      platformIds = fields.flatMap(_._2.map(_.platformId))
      platforms <- platformRepo.findByIds(platformIds).leftWiden[AppError]
      categoryByPlatformId = platforms.map(p => p.platformId.value -> p.category).toMap
      invalidLinks = fields.flatMap { case (category, links) =>
        links.filterNot(link => categoryByPlatformId.get(link.platformId.value).contains(category))
      }
      _ <- EitherT.cond[F](
        invalidLinks.isEmpty,
        (),
        ValidationError.Invalid(
          "INVALID_PLATFORM",
          s"Платформы не существуют или не относятся к нужной категории поля. ID платформ: ${invalidLinks.map(_.platformId.value).mkString(", ")}"
        ): AppError
      )
    } yield ()

  def buildUpdateDto[F[_]: Async](
    projectRepo: ProjectRepository[F],
    platformRepo: PlatformRepository[F],
    existingProject: Project,
    req: UpdateProjectRequest
  ): EitherT[F, AppError, DtoProjectUpdate] =
    val existingRoleIds = existingProject.roles.map(_.roleId)

    // Set-reconciliation тегов — только если tagIds пришли
    val existingTagIds = existingProject.tags.map(_.tagId)
    val (tagsToInsert, tagsToDelete) = req.tagIds match
      case None => (None, None)
      case Some(incomingIds) => (Some(incomingIds -- existingTagIds), Some(existingTagIds -- incomingIds))

    // Мерж платформ: если хоть одно поле пришло - беру остальные из existingProject
    val anyPlatformDefined = req.repository.isDefined || req.taskTracker.isDefined || req.otherPlatforms.isDefined
    val effectiveRepository = if anyPlatformDefined then Some(req.repository.getOrElse(existingProject.repository)) else None
    val effectiveTaskTracker = if anyPlatformDefined then Some(req.taskTracker.getOrElse(existingProject.taskTracker)) else None
    val effectiveOtherPlatforms = if anyPlatformDefined then Some(req.otherPlatforms.getOrElse(existingProject.otherPlatforms)) else None

    for
      customer <- if req.partnerId.isEmpty && req.userPartnerId.isEmpty then
        EitherT.pure[F, AppError](Option.empty[CustomerRef])
      else
        EitherT.fromEither[F](CustomerRef.fromIds(req.partnerId, req.userPartnerId))
          .flatTap(validateCustomer(projectRepo, _)).map(Option(_))
      // Валидация платформ — только если хотя бы одно поле пришло
      _ <- if anyPlatformDefined then
        validatePlatformLinks(
          platformRepo,
          req.repository.getOrElse(existingProject.repository),
          req.taskTracker.getOrElse(existingProject.taskTracker),
          req.otherPlatforms.getOrElse(existingProject.otherPlatforms)
        )
      else EitherT.pure[F, AppError](())

      // PATCH-семантика ролей: применяются только переданные операции,
      // роли, не упомянутые в запросе, остаются без изменений
      roleReconciliation <- (req.roles, req.roleIdsToDelete) match
        case (None, None) =>
          EitherT.pure[F, AppError](
            (None: Option[Set[ProjectRoleId]], None: Option[List[RoleUpdateData]], None: Option[List[(ProjectRoleId, RoleUpdateData)]])
          )
        case (incomingRolesOpt, deleteIdsOpt) =>
          val unknownRoleIds =
            incomingRolesOpt.map(_.flatMap(_.roleId).toSet).getOrElse(Set.empty) ++
              deleteIdsOpt.getOrElse(Set.empty) --
              existingRoleIds
          val toInsertOpt = incomingRolesOpt.map(_.filter(_.roleId.isEmpty).map(r =>
            RoleUpdateData(r.placesCount, r.minPlacesCount, r.roleTypeId)
          ))
          val toUpdateOpt = incomingRolesOpt.map(_.filter(_.roleId.isDefined).map(r =>
            (r.roleId.get, RoleUpdateData(r.placesCount, r.minPlacesCount, r.roleTypeId))
          ))
          for
            _ <- EitherT.cond[F](
              unknownRoleIds.isEmpty,
              (),
              ValidationError.Invalid(
                "UNKNOWN_ROLE_IDS",
                s"Роли не принадлежат этому проекту. ID ролей: ${unknownRoleIds.map(_.value).mkString(", ")}"
              ): AppError
            )
            occupied <- NonEmptyList.fromList(deleteIdsOpt.fold(List.empty[ProjectRoleId])(_.toList)) match
              case None => EitherT.pure[F, AppError](Set.empty[ProjectRoleId])
              case Some(rolesList) => projectRepo.getOccupiedRoles(rolesList).leftWiden[AppError]
            _ <- EitherT.cond[F](
              occupied.isEmpty,
              (),
              ValidationError.Invalid(
                "ROLES_OCCUPIED",
                s"Невозможно удалить роли, так как на них уже есть участники. ID занятых ролей: ${occupied.map(_.value).mkString(", ")}"
              ): AppError
            )
            // Нельзя уменьшить количество мест ниже числа занятых участников
            occupiedCounts <- NonEmptyList.fromList(toUpdateOpt.fold(List.empty[ProjectRoleId])(_.map(_._1))) match
              case None => EitherT.pure[F, AppError](Map.empty[ProjectRoleId, Int])
              case Some(roleIds) => projectRepo.getOccupiedCounts(roleIds).leftWiden[AppError]
            shrinked = toUpdateOpt.fold(List.empty[(ProjectRoleId, RoleUpdateData)])(identity)
              .filter { case (roleId, data) => occupiedCounts.getOrElse(roleId, 0) > data.placesCount }
            _ <- EitherT.cond[F](
              shrinked.isEmpty,
              (),
              ValidationError.Invalid(
                "PLACES_OCCUPIED",
                s"Невозможно уменьшить количество мест ниже числа занятых. ID ролей: ${shrinked.map(_._1.value).mkString(", ")}"
              ): AppError
            )
          yield (deleteIdsOpt, toInsertOpt, toUpdateOpt)
    yield
      val (roleIdsToDelete, rolesToInsert, rolesToUpdate) = roleReconciliation
      DtoProjectUpdate(
        title = req.title,
        description = req.description,
        prdMeta = req.toDetailsUpdate,
        roleIdsToDelete = roleIdsToDelete,
        rolesToInsert = rolesToInsert,
        rolesToUpdate = rolesToUpdate,
        customer = customer,
        primaryTagId = req.primaryTagId,
        tagsToInsert = tagsToInsert,
        tagsToDelete = tagsToDelete,
        repository = effectiveRepository,
        taskTracker = effectiveTaskTracker,
        otherPlatforms = effectiveOtherPlatforms,
        customCheckpoints = req.customCheckpoints
      )
