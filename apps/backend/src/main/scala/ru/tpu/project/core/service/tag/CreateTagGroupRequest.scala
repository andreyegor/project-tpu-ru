package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class CreateTagGroupRequest(
  groupName: String
)

object CreateTagGroupRequest:
  given Encoder[CreateTagGroupRequest] = deriveEncoder
  given Decoder[CreateTagGroupRequest] = deriveDecoder
  given Schema[CreateTagGroupRequest] = Schema.derived
