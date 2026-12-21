package ru.tpu.project.core.service.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId

case class UpdatePlatformRequest(
  platformId: PlatformId,
  name: String,
  category: PlatformCategory
):
  def toPlatform: Platform =
    Platform(platformId, SafeString.trust(name), category)

object UpdatePlatformRequest:
  given Encoder[UpdatePlatformRequest] = deriveEncoder
  given Decoder[UpdatePlatformRequest] = deriveDecoder
  given Schema[UpdatePlatformRequest] = Schema.derived
