package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.Json
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema
import sttp.tapir.json.circe.*

import java.time.Instant

case class ProjectDraftResponse(
  data: Json,
  updatedAt: Instant
)

object ProjectDraftResponse:
  given Encoder[ProjectDraftResponse] = deriveEncoder
  given Decoder[ProjectDraftResponse] = deriveDecoder
  given Schema[ProjectDraftResponse] = Schema.derived
