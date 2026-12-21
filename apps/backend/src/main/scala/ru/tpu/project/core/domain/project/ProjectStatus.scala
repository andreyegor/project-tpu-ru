package ru.tpu.project.core.domain.project

import io.circe.Decoder
import io.circe.Encoder
import scala.util.Try
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum ProjectStatus(val str: String):
  case Pending extends ProjectStatus("Pending")
  case NeedsRework extends ProjectStatus("NeedsRework")
  case Recruiting extends ProjectStatus("Recruiting")
  case RecruitmentCompleted extends ProjectStatus("RecruitmentCompleted")
  case InProgress extends ProjectStatus("InProgress")
  case Completed extends ProjectStatus("Completed")
  case NotImplemented extends ProjectStatus("NotImplemented")
  case Rejected extends ProjectStatus("Rejected")

object ProjectStatus:

  def fromString(s: String): Option[ProjectStatus] =
    ProjectStatus.values.find(_.str.equalsIgnoreCase(s))

  given Encoder[ProjectStatus] = Encoder.encodeString.contramap(_.str)

  given Decoder[ProjectStatus] = Decoder.decodeString.emap { str =>
    fromString(str).toRight(s"Invalid ProjectStatus: $str")
  }

  given Schema[ProjectStatus] = Schema.derivedEnumeration()

  given Codec[String, ProjectStatus, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      Try(ProjectStatus.valueOf(s)).toEither match
        case Right(v) => DecodeResult.Value(v)
        case Left(_) => DecodeResult.Mismatch(s, s"Invalid ProjectStatus: $s")
    )(_.toString)
