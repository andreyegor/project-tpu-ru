package ru.tpu.project.core.domain.partner

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectPartnerId = NanoId[8]
object ProjectPartnerId:
  def unsafe(s: String): ProjectPartnerId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProjectPartnerId] =
    NanoId.fromString(s)

  def random: ProjectPartnerId =
    NanoId.random

  extension (id: ProjectPartnerId) def value: String = id.asInstanceOf[String]

  given Decoder[ProjectPartnerId] =
    Decoder.decodeString.emap(s => fromString(s).toRight("Invalid partner ID"))

  given Encoder[ProjectPartnerId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ProjectPartnerId] = Schema.string
    .description("Уникальный идентификатор партнера (NanoId, 8 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")")
    .format("nanoid")

  given Meta[ProjectPartnerId] = Meta[String].imap(unsafe)(_.value)
