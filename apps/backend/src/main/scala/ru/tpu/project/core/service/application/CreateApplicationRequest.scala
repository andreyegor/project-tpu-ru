package ru.tpu.project.core.service.application

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.UserId

case class CreateApplicationRequest(
  roleId: ProjectRoleId,
  `type`: ProjectRoleApplicationType,
  studentId: Option[UserId],
)

object CreateApplicationRequest:
  given Decoder[CreateApplicationRequest] = deriveDecoder
  given Encoder[CreateApplicationRequest] = deriveEncoder
  given Schema[CreateApplicationRequest] = Schema.derived
