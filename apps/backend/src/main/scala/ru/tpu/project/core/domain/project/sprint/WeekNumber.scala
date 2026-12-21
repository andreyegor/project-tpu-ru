package ru.tpu.project.core.domain.project.sprint

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError

opaque type WeekNumber = Int

object WeekNumber:

  val First: WeekNumber = 1
  val Second: WeekNumber = 2

  def fromInt(w: Int): Either[AppError, WeekNumber] =
    Either.cond(w == 1 || w == 2, w, ValidationError.Invalid("INVALID_WEEK", "Week must be 1 or 2"))

  extension (w: WeekNumber) def value: Int = w

  given Decoder[WeekNumber] = Decoder.decodeInt.emap { i =>
    fromInt(i).left.map(_.msg)
  }
  given Encoder[WeekNumber] = Encoder.encodeInt.contramap(_.value)
  given Schema[WeekNumber] = Schema.schemaForInt.map(i => fromInt(i).toOption)(_.value)
  given Codec[String, WeekNumber, CodecFormat.TextPlain] =
    Codec.int.mapDecode { i =>
      fromInt(i) match
        case Right(w) => sttp.tapir.DecodeResult.Value(w)
        case Left(err) => sttp.tapir.DecodeResult.Error(i.toString, err)
    }(_.value)
  given Meta[WeekNumber] = Meta[Int].imap(i =>
    fromInt(i).fold(err => throw err, identity)
  )(_.value)
