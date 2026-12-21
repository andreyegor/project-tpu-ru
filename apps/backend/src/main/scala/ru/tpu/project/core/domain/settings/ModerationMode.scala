package ru.tpu.project.core.domain.settings

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum ModerationMode(val str: String):
  case KPP extends ModerationMode("KPP")
  case Inspection extends ModerationMode("Inspection")

object ModerationMode:
  def fromString(s: String): Option[ModerationMode] =
    ModerationMode.values.find(_.str.equalsIgnoreCase(s))

  given Encoder[ModerationMode] = Encoder.encodeString.contramap(_.str)

  given Decoder[ModerationMode] = Decoder.decodeString.emap { str =>
    fromString(str).toRight(s"Invalid ModerationMode: $str")
  }

  given Schema[ModerationMode] = Schema.derivedEnumeration()

  given Codec[String, ModerationMode, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid ModerationMode: $s")
    )(_.str)
