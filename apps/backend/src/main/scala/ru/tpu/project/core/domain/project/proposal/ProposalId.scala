package ru.tpu.project.core.domain.project.proposal

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProposalId = NanoId[16]

object ProposalId:

  def unsafe(s: String): ProposalId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ProposalId] =
    NanoId.fromString(s)

  def random: ProposalId =
    NanoId.random

  extension (id: ProposalId) def value: String = id.asInstanceOf[String]

  given Decoder[ProposalId] =
    Decoder.decodeString.map(ProposalId.unsafe)
  given Encoder[ProposalId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ProposalId] = Schema.string
    .description("Уникальный идентификатор заявки на изменение проекта (NanoId, 16 символов)")
    .format("nanoid")

  given Codec[String, ProposalId, CodecFormat.TextPlain] =
    Codec.string.map(ProposalId.unsafe)(_.value)

  given Meta[ProposalId] = Meta[String].imap(unsafe)(_.value)
