package ru.tpu.project.core.service.checkpoint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId

case class CreateCheckpointResponse(checkpointId: ProjectCheckpointId)

object CreateCheckpointResponse:
  given Encoder[CreateCheckpointResponse] = deriveEncoder
  given Decoder[CreateCheckpointResponse] = deriveDecoder
  given Schema[CreateCheckpointResponse] = Schema.derived
