package ru.tpu.project.core.domain.project.platform

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type PlatformId = NanoId[16]

object PlatformId:
  def unsafe(value: String): PlatformId =
    NanoId.unsafe(value)

  def random: PlatformId =
    NanoId.random

  def fromString(s: String): Option[PlatformId] =
    NanoId.fromString(s)

  extension (id: PlatformId) def value: String = id.asInstanceOf[String]

  given Encoder[PlatformId] = Encoder.encodeString.contramap(_.value)
  given Decoder[PlatformId] = Decoder.decodeString.map(PlatformId.unsafe)
  given Schema[PlatformId] = Schema.string
  given Codec[String, PlatformId, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      PlatformId.fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid PlatformId: $s")
    )(_.value)
