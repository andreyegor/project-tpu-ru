package ru.tpu.project.core.domain.user

import doobie.util.Get
import doobie.util.Put
import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import io.circe.KeyDecoder
import io.circe.KeyEncoder
import org.http4s.ParseFailure
import org.http4s.QueryParamDecoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.Schema

opaque type UserId = Int

object UserId:
  def apply(u: Int): UserId = u
  def fromOption(s: String): Option[UserId] = s.toIntOption
  extension (u: UserId) def value: Int = u

  given Ordering[UserId] = Ordering.by(_.value)

  given Get[UserId] =
    Get[Int].map(UserId(_))
  given Put[UserId] =
    Put[Int].contramap(_.value)
  given Decoder[UserId] =
    Decoder.decodeInt.map(UserId(_))
  given Encoder[UserId] =
    Encoder.encodeInt.contramap(_.value)
  given KeyEncoder[UserId] = KeyEncoder.instance(_.value.toString)
  given KeyDecoder[UserId] = KeyDecoder.instance { str =>
    try Some(UserId(str.toInt))
    catch { case _: NumberFormatException => None }
  }

  given QueryParamDecoder[UserId] =
    QueryParamDecoder[String].emap { str =>
      try Right(UserId(str.toInt))
      catch
        case _: IllegalArgumentException =>
          Left(ParseFailure("Invalid UserID", s"'$str' is not a valid Int"))
    }

  given Schema[UserId] = Schema.schemaForInt.map(i => Some(UserId(i)))(_.value)

  given Codec[String, UserId, CodecFormat.TextPlain] =
    Codec.int.map(UserId(_))(_.value)
