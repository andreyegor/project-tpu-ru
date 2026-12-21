package ru.tpu.project.core.domain.project.tag

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectTagId = NanoId[16]

object ProjectTagId:
  def unsafe(value: String): ProjectTagId =
    NanoId.unsafe(value)

  def random: ProjectTagId =
    NanoId.random

  def fromString(s: String): Option[ProjectTagId] =
    NanoId.fromString(s)

  extension (id: ProjectTagId) def value: String = id.asInstanceOf[String]

  given Encoder[ProjectTagId] = Encoder.encodeString.contramap(_.toString)
  given Decoder[ProjectTagId] = Decoder.decodeString.map(ProjectTagId.unsafe)
  given Schema[ProjectTagId] = Schema.string
  given Codec[String, ProjectTagId, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      ProjectTagId.fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid ProjectTagId: $s")
    )(_.value)
