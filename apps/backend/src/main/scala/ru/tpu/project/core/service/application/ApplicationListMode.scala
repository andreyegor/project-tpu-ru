package ru.tpu.project.core.service.application

import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum ApplicationListMode:
  case AsStudent
  case AsOwner

object ApplicationListMode:
  private val byName: Map[String, ApplicationListMode] =
    ApplicationListMode.values.map(m => m.toString -> m).toMap

  given Codec[String, ApplicationListMode, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      byName.get(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid mode: $s. Valid: ${byName.keys.mkString(", ")}")
    )(_.toString)

  given Schema[ApplicationListMode] = Schema.derivedEnumeration()
