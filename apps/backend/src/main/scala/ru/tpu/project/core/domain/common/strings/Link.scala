package ru.tpu.project.core.domain.common.strings

import io.circe.Decoder
import io.circe.Encoder
import scala.util.matching.Regex
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError

opaque type Link = LimitedString[8, 2047]

object Link:
  private val linkPattern: Regex =
    """https?:\/\/(www\.)?[-a-zA-Z0-9@:%._\+~#=]{1,256}\.[a-zA-Z0-9()]{1,6}\b([-a-zA-Z0-9()@:%_\+.~#?&//=]*)""".r

  def from(s: String): Either[ValidationError, Link] =
    for {
      limitedStr <- LimitedString.from[8, 2047](s)
      _ <-
        if linkPattern.matches(s) then Right(())
        else
          Left(
            ValidationError.Invalid(
              "INVALID_LINK",
              "Link format is invalid."
            )
          )
    } yield limitedStr

  def unsafe(s: String): Link =
    from(s) match
      case Right(v) => v
      case Left(err) => throw new IllegalArgumentException(err.toString)

  def trust(s: String): Link = LimitedString.trust[8, 2047](s)

  extension (l: Link) inline def value: String = l.asInstanceOf[String]

  inline given Encoder[Link] =
    Encoder[String].contramap(_.value.toString)

  inline given Decoder[Link] =
    Decoder[String].emap { s =>
      from(s) match
        case Right(v) => Right(v)
        case Left(err) => Left(err.toString)
    }

  given Schema[Link] = Schema.string
