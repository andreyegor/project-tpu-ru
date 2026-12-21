package ru.tpu.project.core.domain.project

import scala.util.Try
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult

enum ProjectType(val str: String):
  case Study extends ProjectType("Study")
  case Case extends ProjectType("Case")
  case Real extends ProjectType("Real")

object ProjectType:
  def fromString(str: String) =
    ProjectType.values.find(_.str == str)

  given Codec[String, ProjectType, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      Try(ProjectType.valueOf(s)).toEither match
        case Right(v) => DecodeResult.Value(v)
        case Left(_) => DecodeResult.Mismatch(s, s"Invalid ProjectType: $s")
    )(_.toString)
