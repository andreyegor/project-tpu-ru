package ru.tpu.project.core.http

import cats.data.EitherT
import cats.effect.Concurrent
import cats.syntax.all.*
import io.circe.Decoder
import org.http4s.*
import org.http4s.circe.CirceEntityDecoder.*

import java.nio.charset.StandardCharsets

import ru.tpu.project.core.domain.error.AppError

object AppHttpHandler:

  def handleAppError[F[_]: Concurrent](
    result: EitherT[F, AppError, F[Response[F]]]
  ): F[Response[F]] =
    result.foldF(_.toResponse[F], identity)

  extension [F[_]: Concurrent](req: Request[F])
    def decodeAndHandle[A: Decoder](
      handleValid: A => EitherT[F, AppError, F[Response[F]]]
    )(
      handleEmpty: => EitherT[F, AppError, F[Response[F]]]
    ): F[Response[F]] =
      req.body.compile.toVector.flatMap { bodyBytes =>
        if (bodyBytes.isEmpty) then handleAppError(handleEmpty)
        else
          io.circe.parser.decode[A](
            new String(bodyBytes.toArray, StandardCharsets.UTF_8)
          ) match
            case Right(payload) =>
              handleAppError(handleValid(payload))
            case Left(err) =>
              Response[F](Status.BadRequest)
                .withEntity(s"Invalid JSON: ${err.getMessage}")
                .pure[F]
      }

  @deprecated("Да это более чисто, но с точки зрения вызова неудобно")
  def oldHandleAppError[F[_]: Concurrent](
    result: EitherT[F, AppError, Response[F]]
  ): F[Response[F]] =
    result.foldF(_.toResponse[F], _.pure[F])

  extension [F[_]: Concurrent](req: Request[F])
    @deprecated("Да это более чисто, но с точки зрения вызова неудобно")
    def oldDecodeAndHandle[A: Decoder](
      handleValid: A => EitherT[F, AppError, Response[F]]
    ): F[Response[F]] =
      req.attemptAs[A].value.flatMap:
        case Left(df) =>
          Response[F](Status.BadRequest)
            .withEntity(df.getCause.toString)
            .pure[F]

        case Right(a) =>
          handleValid(a)
            .foldF(
              _.toResponse[F],
              _.pure[F]
            )
