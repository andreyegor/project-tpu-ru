package ru.tpu.project.core.domain.score

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type TransactionId = NanoId[16]

object TransactionId:

  def unsafe(s: String): TransactionId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[TransactionId] =
    NanoId.fromString(s)

  def random: TransactionId =
    NanoId.random

  extension (id: TransactionId) def value: String = id.asInstanceOf[String]

  given Decoder[TransactionId] =
    Decoder.decodeString.map(TransactionId.unsafe)
  given Encoder[TransactionId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[TransactionId] = Schema.string
    .description("Уникальный идентификатор транзакции (NanoId, 16 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")\")")
    .format("nanoid")

  given Codec[String, TransactionId, CodecFormat.TextPlain] =
    Codec.string.map(TransactionId.unsafe)(_.value)

  given Meta[TransactionId] = Meta[String].imap(unsafe)(_.value)
