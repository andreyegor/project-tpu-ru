package ru.tpu.project.core.domain.project.sprint

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError

opaque type SprintId = String

object SprintId:

  // Формат дефолтных спринтов: YYYYMM_S1 / YYYYMM_S2 (9 символов, VARCHAR(16))
  private val sprintIdPattern = """\d{6}_S[12]""".r

  def isValid(s: String): Boolean =
    sprintIdPattern.matches(s)

  def from(s: String): Either[ValidationError, SprintId] =
    if isValid(s) then Right(s)
    else Left(ValidationError.Invalid("INVALID_SPRINT_ID", s"SprintId must match format YYYYMM_S1|YYYYMM_S2, got: $s"))

  def unsafe(s: String): SprintId =
    from(s) match
      case Right(id) => id
      case Left(err) => throw new IllegalArgumentException(err.toString)

  def fromString(s: String): Option[SprintId] =
    Option.when(isValid(s))(s)

  extension (id: SprintId) def value: String = id

  given Encoder[SprintId] =
    Encoder.encodeString.contramap(_.value)

  given Decoder[SprintId] =
    Decoder.decodeString.emap { s =>
      from(s) match
        case Right(id) => Right(id)
        case Left(err) => Left(err.toString)
    }

  given Schema[SprintId] = Schema.string
    .description("Уникальный идентификатор спринта (формат YYYYMM_S1|YYYYMM_S2, например \"202609_S1\")")
    .format("sprint-id")

  given Codec[String, SprintId, CodecFormat.TextPlain] =
    Codec.string.mapDecode { s =>
      fromString(s) match
        case Some(id) => DecodeResult.Value(id)
        case None => DecodeResult.Error(s, new IllegalArgumentException(s"Invalid SprintId in: $s"))
    }(_.value)

  given doobie.Meta[SprintId] =
    doobie.Meta[String].imap(unsafe)(_.value)
