package ru.tpu.project.core.domain.user.usecase.dto

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.SkillId

case class UserRoleTypeSkillIds(
  roleTypeId: ProjectRoleTypeId,
  skillIds: List[SkillId]
)

object UserRoleTypeSkillIds:
  given Encoder[UserRoleTypeSkillIds] = deriveEncoder
  given Decoder[UserRoleTypeSkillIds] = deriveDecoder
  given Schema[UserRoleTypeSkillIds] = Schema.derived
