package ru.tpu.project.core.http

import cats.data.EitherT
import cats.effect.Concurrent
import cats.syntax.all.*
import io.circe.Decoder
import org.http4s.Request
import org.http4s.circe.CirceEntityDecoder.*

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError

object DecodeValidate:
  extension [F[_]: Concurrent](req: Request[F])
    def decodeAsValidated[A: Decoder]: EitherT[F, AppError, A] =
      EitherT(
        req
          .attemptAs[A]
          .value
          .map(_.leftMap(e => ValidationError.Invalid("VALIDATION_ERROR", e.getMessage)))
      )
