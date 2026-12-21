package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.tag.TagGroupId

case class CreateTagRequest(
  tagName: String,
  groupId: TagGroupId
)

object CreateTagRequest:
  given Encoder[CreateTagRequest] = deriveEncoder
  given Decoder[CreateTagRequest] = deriveDecoder
  given Schema[CreateTagRequest] = Schema.derived
