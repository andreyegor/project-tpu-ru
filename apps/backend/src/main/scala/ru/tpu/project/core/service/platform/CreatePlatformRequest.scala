package ru.tpu.project.core.service.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.platform.PlatformCategory

case class CreatePlatformRequest(
  name: String,
  category: PlatformCategory
)

object CreatePlatformRequest:
  given Encoder[CreatePlatformRequest] = deriveEncoder
  given Decoder[CreatePlatformRequest] = deriveDecoder
  given Schema[CreatePlatformRequest] = Schema.derived
