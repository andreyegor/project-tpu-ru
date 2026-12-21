package ru.tpu.project.core.domain.score

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.sprint.WorkHours

opaque type ScoreAmount = Int
object ScoreAmount:
  val Zero: ScoreAmount = 0

  def fromInt(value: Int): Either[AppError, ScoreAmount] =
    Either.cond(value >= 0, value, ValidationError.Invalid("INVALID_SCORE", "Количество баллов/часов не может быть отрицательным"))

  def fromWorkHours(hours: WorkHours): ScoreAmount =
    hours.value

  extension (score: ScoreAmount)
    def value: Int = score
    def +(other: ScoreAmount): ScoreAmount = score + other
    def -(other: ScoreAmount): Either[AppError, ScoreAmount] = ScoreAmount.fromInt(score - other)

  given Decoder[ScoreAmount] = Decoder.decodeInt.emap { s =>
    fromInt(s).left.map(_.msg)
  }
  given Encoder[ScoreAmount] = Encoder.encodeInt.contramap(_.value)
  given Schema[ScoreAmount] = Schema.schemaForInt.map(s => fromInt(s).toOption)(_.value)
  given Codec[String, ScoreAmount, CodecFormat.TextPlain] =
    Codec.int.mapDecode { s =>
      fromInt(s) match
        case Right(sa) => sttp.tapir.DecodeResult.Value(sa)
        case Left(err) => sttp.tapir.DecodeResult.Error(s.toString, err)
    }(_.value)
  given Meta[ScoreAmount] = Meta[Int].imap(s =>
    fromInt(s).fold(err => throw err, identity)
  )(_.value)
