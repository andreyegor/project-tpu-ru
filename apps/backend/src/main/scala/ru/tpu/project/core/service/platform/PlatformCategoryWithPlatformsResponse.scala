package ru.tpu.project.core.service.platform

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory

case class PlatformCategoryWithPlatformsResponse(
  category: PlatformCategory,
  platforms: List[Platform]
)

object PlatformCategoryWithPlatformsResponse:
  given Encoder[PlatformCategoryWithPlatformsResponse] = deriveEncoder
  given Decoder[PlatformCategoryWithPlatformsResponse] = deriveDecoder
  given Schema[PlatformCategoryWithPlatformsResponse] = Schema.derived
