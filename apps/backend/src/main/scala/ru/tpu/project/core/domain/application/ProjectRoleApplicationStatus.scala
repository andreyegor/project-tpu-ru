package ru.tpu.project.core.domain.project.role.application

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import org.http4s.ParseFailure
import org.http4s.QueryParamDecoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum ProjectRoleApplicationStatus(val name: String):
  case Pending extends ProjectRoleApplicationStatus("Pending")
  case Approved extends ProjectRoleApplicationStatus("Approved")
  case Rejected extends ProjectRoleApplicationStatus("Rejected")
  case Closed extends ProjectRoleApplicationStatus("Closed")
  case Cancelled extends ProjectRoleApplicationStatus("Cancelled")

object ProjectRoleApplicationStatus:
  private def fromStringUnsafe(name: String): ProjectRoleApplicationStatus =
    byName.get(name) match
      case Some(status) => status
      case None => throw new IllegalArgumentException("Invalid role")

  private val byName: Map[String, ProjectRoleApplicationStatus] =
    ProjectRoleApplicationStatus.values.map(p => p.name -> p).toMap

  given Meta[ProjectRoleApplicationStatus] =
    Meta[String].timap(ProjectRoleApplicationStatus.fromStringUnsafe)(_.name)

  given Encoder[ProjectRoleApplicationStatus] =
    Encoder.encodeString.contramap(_.name)

  given Decoder[ProjectRoleApplicationStatus] = Decoder.decodeString.emap: str =>
    byName.get(str) match
      case Some(value) => Right(value)
      case None => Left(s"Invalid status: $str")

  given QueryParamDecoder[ProjectRoleApplicationStatus] =
    QueryParamDecoder[String].emap { str =>
      byName.get(str) match
        case Some(value) => Right(value)
        case None =>
          Left(
            ParseFailure(
              "Invalid Status",
              s"$str is not a valid ProjectRoleApplicationStatus"
            )
          )
    }

  given Codec[String, ProjectRoleApplicationStatus, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      values.find(_.name.equalsIgnoreCase(s)) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid status: $s. Valid: ${byName.keys.mkString(", ")}")
    )(_.name)

  given Schema[ProjectRoleApplicationStatus] = Schema.derivedEnumeration()
