package ru.tpu.project.core.domain.user.roles.mentor

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability

case class Mentor(
  userId: UserId
) extends Role:
  override val typeMeta = Mentor

object Mentor extends RoleObject:
  override val capabilities = Set(
    UserCapability.CanCreateProjects,
    UserCapability.CanManageOwnProjects,
    UserCapability.CanManageOwnProjectsApplications,
    UserCapability.CanManageOwnProjectTeams,
    UserCapability.CanGradeSprintHours,
    UserCapability.CanGradeOwnSprintHours,
    UserCapability.CanPendProjects,
    UserCapability.CanNotImplementOwnProject,
    UserCapability.CanViewOwnReviewComment
  )
  override val managedAutomatically = false
  override val name = "Mentor"
  given Encoder[Mentor] = deriveEncoder
  given Decoder[Mentor] = deriveDecoder
