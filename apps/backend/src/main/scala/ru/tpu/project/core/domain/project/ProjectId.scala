package ru.tpu.project.core.domain.project

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectId = NanoId[8]

object ProjectId:

  def unsafe(s: String): ProjectId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProjectId] =
    NanoId.fromString(s)

  def random: ProjectId =
    NanoId.random

  extension (id: ProjectId) def value: String = id.asInstanceOf[String]

  given Decoder[ProjectId] =
    Decoder.decodeString.map(ProjectId.unsafe)
  given Encoder[ProjectId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ProjectId] = Schema.string
    .description("Уникальный идентификатор проекта (NanoId, 8 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")\")")
    .format("nanoid")

  given Codec[String, ProjectId, CodecFormat.TextPlain] =
    Codec.string.map(ProjectId.unsafe)(_.value)

  given Meta[ProjectId] = Meta[String].imap(unsafe)(_.value)
