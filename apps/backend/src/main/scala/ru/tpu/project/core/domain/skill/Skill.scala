package ru.tpu.project.core.domain.skill

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

case class Skill(
  skillId: SkillId,
  skillName: SafeString[0, 128],
  roleTypeId: ProjectRoleTypeId
) derives Encoder, Decoder

object Skill:
  given Schema[Skill] = Schema.derived
