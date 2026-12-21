package ru.tpu.project.core.domain.skill

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type SkillId = NanoId[16]
object SkillId:
  def unsafe(s: String): SkillId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[SkillId] =
    NanoId.fromString(s)

  def random: SkillId =
    NanoId.random

  extension (id: SkillId) def value: String = id.asInstanceOf[String]

  given Decoder[SkillId] =
    Decoder.decodeString.map(SkillId.unsafe)
  given Encoder[SkillId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[SkillId] = Schema.string
    .description("Уникальный идентификатор скила (NanoId, 16 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")\")")
    .format("nanoid")

  given Meta[SkillId] = Meta[String].imap(unsafe)(_.value)
