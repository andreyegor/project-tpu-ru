package ru.tpu.project.http.middleware

import cats.data.EitherT
import cats.effect.Concurrent
import cats.syntax.all.*
import sttp.model.StatusCode

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.error.AccessError.AuthorizationFailed
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir

object AuthenticationMiddleware:
  def securityLogic[F[_]: Concurrent](
    tokensBuilder: TokensBuilder[F]
  ): Option[SessionAccessToken] => F[Either[(StatusCode, ErrorPayload), UserId]] =
    (accessTokenValue: Option[SessionAccessToken]) =>
      val authorizationFailed = AuthorizationFailed(
        "AUTHORIZATION_FAILED",
        "Access token cookie is missing or invalid. Authorization failed"
      )

      (for {
        token <- EitherT.fromOption[F](
          accessTokenValue,
          authorizationFailed
        )
        userId <- tokensBuilder
          .decodeAccessToken(token)
          .toRight(authorizationFailed)
      } yield userId).value.map(_.leftMap(appErrorToTapir))

  def optionalSecurityLogic[F[_]: Concurrent](
    tokensBuilder: TokensBuilder[F]
  ): Option[SessionAccessToken] => F[Either[(StatusCode, ErrorPayload), Option[UserId]]] =
    (accessTokenValue: Option[SessionAccessToken]) =>
      val resolved: F[Option[UserId]] = accessTokenValue match
        case None => Option.empty[UserId].pure[F]
        case Some(token) => tokensBuilder.decodeAccessToken(token).value
      resolved.map(opt => Right[(StatusCode, ErrorPayload), Option[UserId]](opt))
