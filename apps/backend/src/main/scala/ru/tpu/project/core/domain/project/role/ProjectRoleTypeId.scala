package ru.tpu.project.core.domain.project.role

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectRoleTypeId = NanoId[16]

object ProjectRoleTypeId:
  def random: ProjectRoleTypeId =
    NanoId.random[16]

  def unsafe(s: String): ProjectRoleTypeId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProjectRoleTypeId] =
    NanoId.fromString(s)

  extension (id: ProjectRoleTypeId) def value: String = id.asInstanceOf[String]

  given Meta[ProjectRoleTypeId] = Meta[String].imap(unsafe)(_.value)
  given Encoder[ProjectRoleTypeId] = Encoder.encodeString.contramap(_.value)
  given Decoder[ProjectRoleTypeId] = Decoder.decodeString.map(ProjectRoleTypeId.unsafe)
  given Schema[ProjectRoleTypeId] = Schema.string
  given Codec[String, ProjectRoleTypeId, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      ProjectRoleTypeId.fromString(s) match
        case Some(v) => DecodeResult.Value(v)
        case None => DecodeResult.Mismatch(s, s"Invalid ProjectRoleTypeId: $s")
    )(_.value)
