package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString

case class ModeratorCommentResponse(
  comment: Option[SafeString[0, 1023]]
)

object ModeratorCommentResponse:
  given Decoder[ModeratorCommentResponse] = deriveDecoder

  given Encoder[ModeratorCommentResponse] = deriveEncoder

  given Schema[ModeratorCommentResponse] = Schema.derived
