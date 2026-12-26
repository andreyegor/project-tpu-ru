package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRole
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.user.UserId

case class ProjectRoleView(
  roleId: ProjectRoleId,
  roleType: ProjectRoleType,
  placesCount: Int,
  minPlacesCount: Int,
  places: Set[UserId],
  skills: Set[Skill],
  applicationsCount: Int,
  isAppliedByMe: Option[Boolean],
  hasPendingInvitation: Option[Boolean],
  relevance: Double = 0.0,
)

object ProjectRoleView:
  given Encoder[ProjectRoleView] = deriveEncoder
  given Decoder[ProjectRoleView] = deriveDecoder
  given Schema[ProjectRoleView] = Schema.derived

  def fromRole(
    role: ProjectRole,
    count: Int = 0,
    isApplied: Option[Boolean] = None,
    hasPendingInvitation: Option[Boolean] = None,
    relevance: Double = 0.0
  ): ProjectRoleView =
    ProjectRoleView(role.roleId, role.roleType, role.placesCount, role.minPlacesCount, role.places, role.skills, count, isApplied, hasPendingInvitation, relevance)
