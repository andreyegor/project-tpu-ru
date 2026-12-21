package ru.tpu.project.core.domain.project.tag

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type TagGroupId = NanoId[16]

object TagGroupId:
  def unsafe(value: String): TagGroupId =
    NanoId.unsafe(value)

  def random: TagGroupId =
    NanoId.random

  def fromString(s: String): Option[TagGroupId] =
    NanoId.fromString(s)

  extension (id: TagGroupId) def value: String = id.asInstanceOf[String]

  given Encoder[TagGroupId] = Encoder.encodeString.contramap(_.toString)
  given Decoder[TagGroupId] = Decoder.decodeString.map(TagGroupId.unsafe)
  given Schema[TagGroupId] = Schema.string
  given Codec[String, TagGroupId, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      TagGroupId.fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid TagGroupId: $s")
    )(_.value)
