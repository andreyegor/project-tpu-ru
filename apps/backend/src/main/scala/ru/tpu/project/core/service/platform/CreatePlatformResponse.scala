package ru.tpu.project.core.service.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformId

case class CreatePlatformResponse(
  platformId: PlatformId
)

object CreatePlatformResponse:
  def fromPlatform(platform: Platform): CreatePlatformResponse =
    CreatePlatformResponse(platform.platformId)

  given Encoder[CreatePlatformResponse] = deriveEncoder
  given Decoder[CreatePlatformResponse] = deriveDecoder
  given Schema[CreatePlatformResponse] = Schema.derived
