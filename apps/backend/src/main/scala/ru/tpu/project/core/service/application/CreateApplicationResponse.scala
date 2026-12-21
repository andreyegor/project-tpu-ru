package ru.tpu.project.core.service.application

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId

case class CreateApplicationResponse(applicationId: ProjectRoleApplicationId)

object CreateApplicationResponse:
  given Decoder[CreateApplicationResponse] = deriveDecoder
  given Encoder[CreateApplicationResponse] = deriveEncoder
  given Schema[CreateApplicationResponse] = Schema.derived
