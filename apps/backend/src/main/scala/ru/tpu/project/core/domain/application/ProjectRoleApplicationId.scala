package ru.tpu.project.core.domain.project.role.application

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectRoleApplicationId = NanoId[16]

object ProjectRoleApplicationId:

  def unsafe(s: String): ProjectRoleApplicationId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProjectRoleApplicationId] =
    NanoId.fromString(s)

  def random: ProjectRoleApplicationId =
    NanoId.random

  extension (id: ProjectRoleApplicationId) def value: String = id.asInstanceOf[String]

  given Decoder[ProjectRoleApplicationId] =
    Decoder.decodeString.map(ProjectRoleApplicationId.unsafe)
  given Encoder[ProjectRoleApplicationId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ProjectRoleApplicationId] = Schema.string
    .description("Уникальный идентификатор проекта (NanoId, 16 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")\")")
    .format("nanoid")

  given Codec[String, ProjectRoleApplicationId, CodecFormat.TextPlain] =
    Codec.string.map(ProjectRoleApplicationId.unsafe)(_.value)

  given Meta[ProjectRoleApplicationId] = Meta[String].imap(unsafe)(_.value)
