package ru.tpu.project.core.domain.project.sprint

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum GradingState(val str: String):
  case LockedBeforeMidweek extends GradingState("LockedBeforeMidweek")
  case Open extends GradingState("Open")
  case WarningNeedsGrading extends GradingState("WarningNeedsGrading")
  case DangerNeedsGrading extends GradingState("DangerNeedsGrading")
  case Closed extends GradingState("Closed")
  case BlockedOverdue extends GradingState("BlockedOverdue")

object GradingState:
  def fromString(s: String): Option[GradingState] =
    GradingState.values.find(_.str.equalsIgnoreCase(s))

  given Encoder[GradingState] = Encoder.encodeString.contramap(_.str)

  given Decoder[GradingState] = Decoder.decodeString.emap { str =>
    fromString(str).toRight(s"Invalid GradingState: $str")
  }

  given Schema[GradingState] = Schema.derivedEnumeration()

  given Codec[String, GradingState, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Error(s, new Exception(s"Invalid GradingState: $s"))
    )(_.str)
