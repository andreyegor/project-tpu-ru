package ru.tpu.project.core.domain.common.strings

import io.circe.Decoder
import io.circe.Encoder
import scala.annotation.publicInBinary
import scala.compiletime.constValue
import scala.compiletime.error
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError

opaque type LimitedString[Min <: Int, Max <: Int] = String

object LimitedString:
  @publicInBinary
  private[LimitedString] def make[Min <: Int, Max <: Int](
    s: String
  ): LimitedString[Min, Max] =
    new LimitedString[Min, Max](s)

  inline def validateBounds[Min <: Int, Max <: Int](): Unit =
    inline if constValue[Min] < 0 then
      error(f"Min must be >= 0 (Min now is ${constValue[Min]})")
    else inline if constValue[Max] < constValue[Min] then
      error(
        f"Max must be >= Min (Max now is ${constValue[Max]} while Min is ${constValue[Min]})"
      )
    else ()

  inline def from[Min <: Int & Singleton, Max <: Int & Singleton](
    s: String
  ): Either[ValidationError, LimitedString[Min, Max]] =
    validateBounds[Min, Max]()

    if s.length >= constValue[Min] && s.length <= constValue[Max] then
      Right(make[Min, Max](s))
    else
      Left(
        ValidationError.Invalid(
          "INVALID_LENGTH",
          s"String length should be between ${constValue[Min]} and ${constValue[Max]} (${s.length} now)"
        )
      )

  inline def unsafe[Min <: Int & Singleton, Max <: Int & Singleton](
    s: String
  ): LimitedString[Min, Max] =
    from[Min, Max](s) match
      case Right(v) => v
      case Left(err) => throw err

  inline def trust[Min <: Int & Singleton, Max <: Int & Singleton](
    s: String
  ): LimitedString[Min, Max] = make[Min, Max](s)

  extension [Min <: Int & Singleton, Max <: Int & Singleton](l: LimitedString[Min, Max]) inline def value: String = l

  inline given [Min <: Int & Singleton, Max <: Int & Singleton]: Encoder[LimitedString[Min, Max]] =
    Encoder[String].contramap(_.value)

  inline given [Min <: Int & Singleton, Max <: Int & Singleton]: Decoder[LimitedString[Min, Max]] =
    Decoder[String].emap { s =>
      from[Min, Max](s) match
        case Right(v) => Right(v)
        case Left(err) => Left(err.toString)
    }

  given [Min <: Int, Max <: Int]: Schema[LimitedString[Min, Max]] = Schema.string
