package ru.tpu.project.core.domain.common.strings

import io.circe.Decoder
import io.circe.Encoder
import scala.util.matching.Regex
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError

opaque type Email = LimitedString[3, 254]

object Email:
  private val emailPattern: Regex =
    """^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$""".r

  private def isValidDomain(email: String): Boolean =
    val parts = email.split("@")
    if parts.length != 2 then return false

    val domain = parts(1)
    domain.contains(".") && domain.nonEmpty && !domain.startsWith(
      "."
    ) && !domain.endsWith(
      "."
    )

  def from(s: String): Either[ValidationError, Email] =
    for {
      limitedStr <- LimitedString.from[3, 254](s)
      _ <-
        if emailPattern.matches(s) && isValidDomain(s) then Right(())
        else
          Left(
            ValidationError.Invalid(
              "INVALID_EMAIL",
              "Email address format is invalid or domain is incorrect"
            )
          )
    } yield limitedStr

  def unsafe(s: String): Email =
    from(s) match
      case Right(v) => v
      case Left(err) => throw new IllegalArgumentException(err.toString)

  def trust(s: String): Email =
    LimitedString.trust[3, 254](s)

  extension (e: Email) inline def value = e.asInstanceOf[String]

  inline given Encoder[Email] =
    Encoder[String].contramap(_.value.toString)

  inline given Decoder[Email] =
    Decoder[String].emap { s =>
      from(s) match
        case Right(v) => Right(v)
        case Left(err) => Left(err.toString)
    }

  given Schema[Email] = Schema.string
