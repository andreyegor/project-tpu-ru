package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.TagGroupId

case class TagGroupWithTagsResponse(
  groupId: TagGroupId,
  groupName: String,
  tags: List[ProjectTag]
)

object TagGroupWithTagsResponse:
  given Encoder[TagGroupWithTagsResponse] = deriveEncoder
  given Decoder[TagGroupWithTagsResponse] = deriveDecoder
  given Schema[TagGroupWithTagsResponse] = Schema.derived
