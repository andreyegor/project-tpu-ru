package ru.tpu.project.http.routes.auth

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import io.circe.generic.auto.*
import org.http4s.*
import sttp.tapir.*
import sttp.tapir.generic.auto.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.http.SecurityCookiesProvider
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.auth.AuthService
import ru.tpu.project.http.common.TapirCommon.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.middleware.GatewayIdentity

import AuthErrors.loginErrorOutput
import AuthErrors.logoutErrorOutput
import AuthErrors.refreshErrorOutput
import AuthErrors.statusErrorOutput
import AuthOpenApiSchemas.CodeReq

object AuthRoutes:

  private val accessCookieInput =
    cookie[Option[SessionAccessToken]]("accessToken")

  private val refreshCookieInput =
    cookie[Option[SessionRefreshToken]]("refreshToken")

  private val setAccessCookieOutput =
    sttp.tapir.header[String]("Set-Cookie")

  private val setRefreshCookieOutput =
    sttp.tapir.header[String]("Set-Cookie")

  private val loginPublicEndpoint = endpoint.post
    .in("auth")
    .in("login")
    .in(jsonBody[CodeReq])
    .in(header[Option[String]]("Origin"))
    .out(setAccessCookieOutput)
    .out(setRefreshCookieOutput)
    .errorOut(loginErrorOutput)

  private val refreshPublicEndpoint = endpoint.post
    .in("auth")
    .in("refresh")
    .in(accessCookieInput)
    .in(refreshCookieInput)
    .out(setAccessCookieOutput)
    .out(setRefreshCookieOutput)
    .errorOut(refreshErrorOutput)

  private val logoutPublicEndpoint = endpoint.post
    .in("auth")
    .in("logout")
    .in(accessCookieInput)
    .in(refreshCookieInput)
    .out(setAccessCookieOutput)
    .out(setRefreshCookieOutput)
    .errorOut(logoutErrorOutput)

  private val statusAuthedEndpoint = endpoint.get
    .in("auth")
    .in("status")
    .out(jsonBody[UserIDResp])
    .errorOut(statusErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(loginPublicEndpoint, refreshPublicEndpoint, logoutPublicEndpoint).map(_.tag("auth"))

  def authedEndpoints: List[AnyEndpoint] =
    List(statusAuthedEndpoint).map(_.tag("auth"))

  private def tokenHeaders(
    cce: SecurityCookiesProvider,
    tokens: (SessionAccessToken, SessionRefreshToken)
  ): (String, String) =
    val accessCookie = cce.createAccessCookie(tokens._1)
    val refreshCookie = cce.createRefreshCookie(tokens._2)
    (accessCookie.toString, refreshCookie.toString)

  private def clearTokenHeaders(cce: SecurityCookiesProvider): (String, String) =
    (cce.deleteAccesCookie.toString, cce.deleteRefreshCookie.toString)

  def routes[F[_]: Async](
    alg: AuthService[F],
    cce: SecurityCookiesProvider,
    tokensBuilder: TokensBuilder[F],
    requireGateway: Boolean = false
  ): HttpRoutes[F] =
    val gateway = GatewayIdentity.authInput(requireGateway)
    val login = loginPublicEndpoint
      .in(gateway)
      .serverLogic { case (req, referer, subject) =>
        EitherT.fromEither[F](subject)
          .flatMap(user => alg.login(req.code, req.codeVerifier, referer, user))
          .value
          .map(_.leftMap(_.toTapir).map(tokens => tokenHeaders(cce, tokens)))
      }

    val refresh = refreshPublicEndpoint
      .in(gateway)
      .serverLogic { case (_, refreshTokenValue, subject) =>
        val action =
          for {
            user <- EitherT.fromEither[F](subject)
            tokenValue <- EitherT.fromOption[F](
              refreshTokenValue,
              AccessError.Forbidden("INVALID_COOKIE", "Refresh token cookie is missing or invalid. Access Forbidden"): AppError
            )
            tokens <- alg.refresh(tokenValue, user)
          } yield tokenHeaders(cce, tokens)

        action.value.map(_.leftMap(_.toTapir))
      }

    val logout = logoutPublicEndpoint
      .in(gateway)
      .serverLogic { case (_, refreshTokenValue, subject) =>
        val action =
          for {
            user <- EitherT.fromEither[F](subject)
            tokenValue <- EitherT.fromOption[F](
              refreshTokenValue,
              AccessError.Forbidden("INVALID_COOKIE", "Refresh token cookie is missing or invalid. Access Forbidden"): AppError
            )
            _ <- alg.logout(tokenValue, user)
          } yield clearTokenHeaders(cce)

        action.value.map(_.leftMap(_.toTapir))
      }

    val statusServer = statusAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogicSuccess { userID => (_: Unit) =>
        UserIDResp(userID).pure[F]
      }

    serverInterpreter[F].toRoutes(List(login, refresh, logout, statusServer))

  case class UserIDResp(userID: UserId)
