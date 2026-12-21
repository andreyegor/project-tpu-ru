package ru.tpu.project.core.domain.common.lists

import io.circe.Decoder
import io.circe.Encoder
import scala.annotation.publicInBinary
import scala.compiletime.constValue
import scala.compiletime.error
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ValidationError

opaque type LimitedList[Min <: Int, Max <: Int, A] = List[A]

object LimitedList:
  @publicInBinary
  private[LimitedList] def make[Min <: Int, Max <: Int, A](
    values: List[A]
  ): LimitedList[Min, Max, A] =
    values.asInstanceOf[LimitedList[Min, Max, A]]

  inline def validateBounds[Min <: Int, Max <: Int](): Unit =
    inline if constValue[Min] < 0 then
      error(f"Min must be >= 0 (Min now is ${constValue[Min]})")
    else inline if constValue[Max] < constValue[Min] then
      error(
        f"Max must be >= Min (Max now is ${constValue[Max]} while Min is ${constValue[Min]})"
      )
    else ()

  inline def from[Min <: Int & Singleton, Max <: Int & Singleton, A](
    values: List[A]
  ): Either[ValidationError, LimitedList[Min, Max, A]] =
    validateBounds[Min, Max]()

    if values.size >= constValue[Min] && values.size <= constValue[Max] then
      Right(make[Min, Max, A](values))
    else
      Left(
        ValidationError.Invalid(
          "INVALID_LENGTH",
          s"List size should be between ${constValue[Min]} and ${constValue[Max]} (${values.size} now)"
        )
      )

  inline def unsafe[Min <: Int & Singleton, Max <: Int & Singleton, A](
    values: List[A]
  ): LimitedList[Min, Max, A] =
    from[Min, Max, A](values) match
      case Right(value) => value
      case Left(err) => throw err

  inline def trust[Min <: Int & Singleton, Max <: Int & Singleton, A](
    values: List[A]
  ): LimitedList[Min, Max, A] = make[Min, Max, A](values)

  extension [Min <: Int & Singleton, Max <: Int & Singleton, A](l: LimitedList[Min, Max, A]) inline def value: List[A] = l

  inline given [Min <: Int & Singleton, Max <: Int & Singleton, A](using Encoder[List[A]]): Encoder[LimitedList[Min, Max, A]] =
    Encoder[List[A]].contramap(_.value)

  inline given [Min <: Int & Singleton, Max <: Int & Singleton, A](using Decoder[List[A]]): Decoder[LimitedList[Min, Max, A]] =
    Decoder[List[A]].emap { values =>
      from[Min, Max, A](values) match
        case Right(value) => Right(value)
        case Left(err) => Left(err.toString)
    }

  given [Min <: Int, Max <: Int, A](using Schema[List[A]]): Schema[LimitedList[Min, Max, A]] = summon[Schema[List[A]]]
