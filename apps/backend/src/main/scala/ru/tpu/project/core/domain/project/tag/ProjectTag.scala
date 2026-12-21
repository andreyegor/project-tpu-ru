package ru.tpu.project.core.domain.project.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString

case class ProjectTag(
  tagId: ProjectTagId,
  tagName: SafeString[1, 64],
  groupId: TagGroupId
)

object ProjectTag:
  given Encoder[ProjectTag] = deriveEncoder
  given Decoder[ProjectTag] = deriveDecoder
  given Schema[ProjectTag] = Schema.derived
