package ru.tpu.project.core.domain.project.platform

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema
import sttp.tapir.Validator

enum PlatformCategory:
  case Repository
  case TaskTracker
  case OtherPlatforms

object PlatformCategory:
  def fromString(s: String): Option[PlatformCategory] =
    PlatformCategory.values.find(_.toString == s)

  given Encoder[PlatformCategory] = Encoder.encodeString.contramap(_.toString)
  given Decoder[PlatformCategory] = Decoder.decodeString.emap { s =>
    fromString(s).toRight(s"Unknown platform category: $s")
  }

  given Schema[PlatformCategory] =
    Schema.string[PlatformCategory].validate(
      Validator.enumeration(PlatformCategory.values.toList, v => Some(v.toString))
    )

  given Codec[String, PlatformCategory, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid PlatformCategory: $s")
    )(_.toString)

  given Meta[PlatformCategory] =
    Meta[String].imap(s => fromString(s).getOrElse(throw new IllegalArgumentException(s"Unknown platform category: $s")))(_.toString)
