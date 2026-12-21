package ru.tpu.project.core.service.tag

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.tag.*

case class CreateTagResponse(
  tagId: ProjectTagId
)

object CreateTagResponse:
  def fromTag(tag: ProjectTag) =
    CreateTagResponse(tag.tagId)
  given Encoder[CreateTagResponse] = deriveEncoder
  given Decoder[CreateTagResponse] = deriveDecoder
  given Schema[CreateTagResponse] = Schema.derived
