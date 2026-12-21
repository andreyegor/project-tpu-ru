package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.SkillId

case class CreateProjectRolePayload(
  roleTypeId: ProjectRoleTypeId,
  placesCount: Int,
  minPlacesCount: Int,
  skillIds: Set[SkillId] = Set.empty
) derives Encoder, Decoder, Schema
