package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.tag.TagGroupId

case class UpdateTagGroupRequest(
  groupId: TagGroupId,
  groupName: String
)

object UpdateTagGroupRequest:
  given Encoder[UpdateTagGroupRequest] = deriveEncoder
  given Decoder[UpdateTagGroupRequest] = deriveDecoder
  given Schema[UpdateTagGroupRequest] = Schema.derived
