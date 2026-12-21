package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class ProjectSearchResponse(
  hits: List[ProjectResponse],
  total: Long,
  offset: Int,
  limit: Int
)

object ProjectSearchResponse:
  given Encoder[ProjectSearchResponse] = deriveEncoder
  given Decoder[ProjectSearchResponse] = deriveDecoder
  given Schema[ProjectSearchResponse] = Schema.derived
