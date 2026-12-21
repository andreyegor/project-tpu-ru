package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.tag.TagGroupId

case class CreateTagGroupResponse(
  groupId: TagGroupId
)

object CreateTagGroupResponse:
  given Encoder[CreateTagGroupResponse] = deriveEncoder
  given Decoder[CreateTagGroupResponse] = deriveDecoder
  given Schema[CreateTagGroupResponse] = Schema.derived
