package ru.tpu.project.core.domain.project.proposal

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

enum ProposalStatus(val str: String):
  case Pending extends ProposalStatus("Pending")
  case Approved extends ProposalStatus("Approved")
  case Rejected extends ProposalStatus("Rejected")

object ProposalStatus:

  def fromString(s: String): Option[ProposalStatus] =
    ProposalStatus.values.find(_.str.equalsIgnoreCase(s))

  given Encoder[ProposalStatus] = Encoder.encodeString.contramap(_.str)

  given Decoder[ProposalStatus] = Decoder.decodeString.emap: str =>
    fromString(str).toRight(s"Invalid ProposalStatus: $str")

  given Schema[ProposalStatus] = Schema.derivedEnumeration()

  given Codec[String, ProposalStatus, CodecFormat.TextPlain] =
    Codec.string.mapDecode(str =>
      fromString(str) match
        case Some(status) => sttp.tapir.DecodeResult.Value(status)
        case None => sttp.tapir.DecodeResult.Error(str, new IllegalArgumentException(s"Invalid ProposalStatus: $str"))
    )(_.str)

  given Meta[ProposalStatus] =
    Meta[String].tiemap(str =>
      fromString(str).toRight(s"Unknown ProposalStatus in DB: $str")
    )(_.str)
