package ru.tpu.project.core.domain.project.role.application

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

enum ProjectRoleApplicationType(val name: String):
  case Application extends ProjectRoleApplicationType("Application")
  case Invitation extends ProjectRoleApplicationType("Invitation")

object ProjectRoleApplicationType:
  private val byName: Map[String, ProjectRoleApplicationType] =
    ProjectRoleApplicationType.values.map(t => t.name -> t).toMap

  private def fromStringUnsafe(name: String): ProjectRoleApplicationType =
    byName.get(name) match
      case Some(t) => t
      case None => throw new IllegalArgumentException(s"Invalid application type: $name")

  given Meta[ProjectRoleApplicationType] =
    Meta[String].timap(fromStringUnsafe)(_.name)

  given Encoder[ProjectRoleApplicationType] =
    Encoder.encodeString.contramap(_.name)

  given Decoder[ProjectRoleApplicationType] = Decoder.decodeString.emap: str =>
    byName.get(str).toRight(s"Invalid application type: $str")

  given Codec[String, ProjectRoleApplicationType, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      byName.get(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid type: $s. Valid: ${byName.keys.mkString(", ")}")
    )(_.name)

  given Schema[ProjectRoleApplicationType] = Schema.derivedEnumeration()
