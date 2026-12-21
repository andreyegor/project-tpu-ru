package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class PromoteProjectRequest(isPromoted: Boolean)

object PromoteProjectRequest:
  given Encoder[PromoteProjectRequest] = deriveEncoder
  given Decoder[PromoteProjectRequest] = deriveDecoder
  given Schema[PromoteProjectRequest] = Schema.derived
