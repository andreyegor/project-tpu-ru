package ru.tpu.project.core.domain.user.roles.moderator

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability

case class Moderator(
  userId: UserId
) extends Role:
  override val typeMeta = Moderator

object Moderator extends RoleObject:
  override val capabilities = Set(
    UserCapability.CanSearchAnyProjects,
    UserCapability.CanUpdateProjectStatus,
    UserCapability.CanManageUserComplaints,
    UserCapability.CanReviewProjects,
    UserCapability.CanViewAnyReviewComment
  )
  override val managedAutomatically = false
  override val name = "Moderator"
  given Encoder[Moderator] = deriveEncoder
  given Decoder[Moderator] = deriveDecoder
