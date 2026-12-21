package ru.tpu.project.core.domain.project.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString

case class ProjectPlatformLink(
  platformId: PlatformId,
  name: SafeString[1, 64],
  url: Link
)

object ProjectPlatformLink:
  given Encoder[ProjectPlatformLink] = deriveEncoder
  given Decoder[ProjectPlatformLink] = deriveDecoder
  given Schema[ProjectPlatformLink] = Schema.derived
