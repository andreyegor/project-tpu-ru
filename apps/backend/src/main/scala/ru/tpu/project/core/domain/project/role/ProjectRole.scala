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
    if placesCount <= 0 then
      Left(ValidationError.Invalid("INVALID_ROLE", "placesCount must be greater than 0"))
    else if minPlacesCount < 0 || minPlacesCount > placesCount then
      Left(ValidationError.Invalid("INVALID_ROLE", "minPlacesCount must be between 0 and placesCount"))
    else
      Right(new ProjectRole(
        roleId,
        roleType,
        placesCount,
        minPlacesCount,
        places,
        skills,
      ))

  given Encoder[ProjectRole] = deriveEncoder[ProjectRole]
  given Decoder[ProjectRole] = deriveDecoder[ProjectRole]
  given Schema[ProjectRole] = Schema.derived[ProjectRole]
