package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.ProjectId

case class CreateProjectResponse(projectId: ProjectId)

object CreateProjectResponse:
  given Encoder[CreateProjectResponse] = deriveEncoder
  given Decoder[CreateProjectResponse] = deriveDecoder
  given Schema[CreateProjectResponse] = Schema.derived
