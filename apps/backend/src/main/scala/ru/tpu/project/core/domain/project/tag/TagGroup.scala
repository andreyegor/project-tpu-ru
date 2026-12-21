package ru.tpu.project.core.domain.project.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString

case class TagGroup(
  groupId: TagGroupId,
  groupName: SafeString[1, 64]
)

object TagGroup:
  given Encoder[TagGroup] = deriveEncoder
  given Decoder[TagGroup] = deriveDecoder
  given Schema[TagGroup] = Schema.derived
