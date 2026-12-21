package ru.tpu.project.core.domain.project.role

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.role.*
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.user.UserId

case class ProjectRole private (
  roleId: ProjectRoleId,
  roleType: ProjectRoleType,
  placesCount: Int,
  minPlacesCount: Int,
  places: Set[UserId],
  skills: Set[Skill],
)

object ProjectRole:
  def create(
    roleId: ProjectRoleId,
    roleType: ProjectRoleType,
    placesCount: Int,
    minPlacesCount: Int,
    places: Set[UserId],
    skills: Set[Skill],
  ) =
    if minPlacesCount <= placesCount then
      Right(new ProjectRole(
        roleId,
        roleType,
        placesCount,
        minPlacesCount,
        places,
        skills,
      ))
    else
      Left(ValidationError.Invalid("INVALID_ROLE", "minPlacesCount should be less or equal placesCount"))

  given Encoder[ProjectRole] = deriveEncoder[ProjectRole]
  given Decoder[ProjectRole] = deriveDecoder[ProjectRole]
  given Schema[ProjectRole] = Schema.derived[ProjectRole]
