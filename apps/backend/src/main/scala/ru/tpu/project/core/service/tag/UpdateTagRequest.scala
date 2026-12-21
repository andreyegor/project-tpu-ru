package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.tag.TagGroupId

case class UpdateTagRequest(
  tagId: ProjectTagId,
  tagName: String,
  groupId: TagGroupId
):
  def toTag: ProjectTag =
    ProjectTag(tagId, SafeString.trust(tagName), groupId)

object UpdateTagRequest:
  given Encoder[UpdateTagRequest] = deriveEncoder
  given Decoder[UpdateTagRequest] = deriveDecoder
  given Schema[UpdateTagRequest] = Schema.derived
