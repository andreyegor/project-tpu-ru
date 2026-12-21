package ru.tpu.project.core.domain.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.Skill

case class UserRoleTypeSkills(
  roleTypeId: ProjectRoleTypeId,
  roleTypeName: SafeString[2, 64],
  skills: List[Skill]
)

object UserRoleTypeSkills:
  given Encoder[UserRoleTypeSkills] = deriveEncoder
  given Decoder[UserRoleTypeSkills] = deriveDecoder
  given Schema[UserRoleTypeSkills] = Schema.derived
