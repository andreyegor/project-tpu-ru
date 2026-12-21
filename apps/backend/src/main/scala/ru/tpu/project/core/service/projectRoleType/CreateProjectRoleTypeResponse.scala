package ru.tpu.project.core.service.projectRoleType

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

case class CreateProjectRoleTypeResponse(roleTypeId: ProjectRoleTypeId)

object CreateProjectRoleTypeResponse:
  given Encoder[CreateProjectRoleTypeResponse] = deriveEncoder
  given Decoder[CreateProjectRoleTypeResponse] = deriveDecoder
  given Schema[CreateProjectRoleTypeResponse] = Schema.derived
