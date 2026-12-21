package ru.tpu.project.core.domain.complaint

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import java.time.Instant

import ru.tpu.project.core.domain.common.id.NanoId
import ru.tpu.project.core.domain.user.UserId

opaque type ComplaintId = NanoId[8]

object ComplaintId:
  def unsafe(s: String): ComplaintId =
    NanoId.unsafe(s)

  def fromString(s: String): Option[ComplaintId] =
    NanoId.fromString(s)

  def random: ComplaintId =
    NanoId.random

  extension (id: ComplaintId) def value: String = id.asInstanceOf[String]

  given Decoder[ComplaintId] =
    Decoder.decodeString.map(ComplaintId.unsafe)

  given Encoder[ComplaintId] =
    Encoder.encodeString.contramap(_.value)

  given Schema[ComplaintId] = Schema.string
    .description("Уникальный идентификатор проекта (NanoId, 8 символов, " +
      "алфавит: \"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz-\")\")")
    .format("nanoid")

  given Codec[String, ComplaintId, CodecFormat.TextPlain] =
    Codec.string.map(ComplaintId.unsafe)(_.value)

  given Meta[ComplaintId] = Meta[String].imap(unsafe)(_.value)

enum ComplaintStatus(val str: String):
  case Pending extends ComplaintStatus("Pending")
  case Resolved extends ComplaintStatus("Resolved")
  case Dismissed extends ComplaintStatus("Dismissed")

object ComplaintStatus:
  def fromString(s: String): Option[ComplaintStatus] =
    ComplaintStatus.values.find(_.str.equalsIgnoreCase(s))

  given Encoder[ComplaintStatus] = Encoder.encodeString.contramap(_.str)
  given Decoder[ComplaintStatus] = Decoder.decodeString.emap { str =>
    fromString(str).toRight(s"Invalid ComplaintStatus: $str")
  }
  given Schema[ComplaintStatus] = Schema.derivedEnumeration()

case class Complaint(
  id: ComplaintId,
  reporterId: UserId,
  targetUserId: UserId,
  reason: String,
  status: ComplaintStatus,
  createdAt: Instant,
  resolvedAt: Option[Instant],
  resolvedBy: Option[UserId]
)

object Complaint:
  given Schema[Complaint] = Schema.derived[Complaint]
