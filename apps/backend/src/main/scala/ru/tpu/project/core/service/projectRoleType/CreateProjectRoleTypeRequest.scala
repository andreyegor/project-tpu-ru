package ru.tpu.project.core.service.projectRoleType

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

case class CreateProjectRoleTypeRequest(name: String)

object CreateProjectRoleTypeRequest:
  given Encoder[CreateProjectRoleTypeRequest] = deriveEncoder
  given Decoder[CreateProjectRoleTypeRequest] = deriveDecoder
  given Schema[CreateProjectRoleTypeRequest] = Schema.derived

case class UpdateProjectRoleTypeRequest(id: ProjectRoleTypeId, name: String)

object UpdateProjectRoleTypeRequest:
  given Encoder[UpdateProjectRoleTypeRequest] = deriveEncoder
  given Decoder[UpdateProjectRoleTypeRequest] = deriveDecoder
  given Schema[UpdateProjectRoleTypeRequest] = Schema.derived
