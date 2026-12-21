package ru.tpu.project.core.domain.project.sprint

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError

// Часы за неделю (не можем же мы 100 часов в неделю поставить?)
opaque type WorkHours = Int
object WorkHours:
  def fromInt(h: Int): Either[AppError, WorkHours] =
    Either.cond(h >= 0 && h <= 40, h, ValidationError.Invalid("INVALID_HOURS", "Hours must be between 0 and 40"))

  extension (h: WorkHours) def value: Int = h

  given Decoder[WorkHours] = Decoder.decodeInt.emap { h =>
    fromInt(h).left.map(_.msg)
  }
  given Encoder[WorkHours] = Encoder.encodeInt.contramap(_.value)
  given Schema[WorkHours] = Schema.schemaForInt.map(h => fromInt(h).toOption)(_.value)
  given Codec[String, WorkHours, CodecFormat.TextPlain] =
    Codec.int.mapDecode { h =>
      fromInt(h) match
        case Right(wh) => sttp.tapir.DecodeResult.Value(wh)
        case Left(err) => sttp.tapir.DecodeResult.Error(h.toString, err)
    }(_.value)
  given Meta[WorkHours] = Meta[Int].imap(h =>
    fromInt(h).fold(err => throw err, identity)
  )(_.value)
