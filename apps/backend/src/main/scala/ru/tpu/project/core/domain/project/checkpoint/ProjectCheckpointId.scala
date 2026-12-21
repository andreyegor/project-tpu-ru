package ru.tpu.project.core.domain.project.checkpoint

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectCheckpointId = NanoId[16]

object ProjectCheckpointId:

  def unsafe(s: String): ProjectCheckpointId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProjectCheckpointId] =
    NanoId.fromString(s)

  def random: ProjectCheckpointId =
    NanoId.random

  extension (id: ProjectCheckpointId) def value: String = id.asInstanceOf[String]

  given Decoder[ProjectCheckpointId] =
    Decoder.decodeString.map(ProjectCheckpointId.unsafe)
  given Encoder[ProjectCheckpointId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ProjectCheckpointId] = Schema.string
    .description("Уникальный идентификатор набора чекпоинтов (NanoId, 16 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")")
    .format("nanoid")

  given Meta[ProjectCheckpointId] = Meta[String].imap(unsafe)(_.value)
