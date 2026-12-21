package ru.tpu.project.core.domain.project.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString

case class Platform(
  platformId: PlatformId,
  name: SafeString[1, 64],
  category: PlatformCategory
)

object Platform:
  given Encoder[Platform] = deriveEncoder
  given Decoder[Platform] = deriveDecoder
  given Schema[Platform] = Schema.derived
