package ru.tpu.project.http.middleware

import cats.Monad
import cats.syntax.all.*
import org.http4s.*
import org.typelevel.ci.CIStringSyntax
import sttp.tapir.extractFromRequest

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.http.SecurityCookiesProvider
import ru.tpu.project.core.domain.error.AccessError.AuthorizationFailed
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.user.UserId

/** Only the dev proxy may supply this header. It must replace any client value. */
object GatewayIdentity:
  private val header = ci"X-TPU-User"
  private val denied = AuthorizationFailed("GATEWAY_IDENTITY", "Sign in with the same TPU account")

  private def parse(values: List[String]): Option[UserId] = values match
    case raw :: Nil => UserId.fromOption(raw).filter(id => id.value > 0 && id.value.toString == raw)
    case _ => None

  // Server-only input. The public API never asks callers to assert their own identity.
  def authInput(required: Boolean) = extractFromRequest[Either[AppError, Option[UserId]]] { request =>
    if required then
      parse(request.headers.filter(_.is(header.toString)).map(_.value).toList).map(Some(_)).toRight(denied)
    else Right(None)
  }

  def checkCookies[F[_]: Monad](cookies: SecurityCookiesProvider, tokens: TokensBuilder[F])(app: HttpApp[F]): HttpApp[F] =
    HttpApp[F] { req =>
      def reject = Response[F](Status.Unauthorized)
        .withEntity(ErrorPayload(denied.code, denied.msg))
        .addCookie(cookies.deleteAccesCookie)
        .addCookie(cookies.deleteRefreshCookie)
        .pure[F]

      val access = cookies.findAccessCookie(req)
      val refresh = cookies.findRefreshCookie(req)
      val owner = parse(req.headers.get(header).toList.flatMap(_.toList.map(_.value)))
      if req.cookies.count(_.name == "accessToken") > 1 || req.cookies.count(_.name == "refreshToken") > 1 then reject
      else if owner.isEmpty && (access.isDefined || refresh.isDefined) then reject
      else
        access match
          case None => app.run(req)
          case Some(token) =>
            tokens.decodeAccessToken(token).value.flatMap:
              case Some(id) if !owner.contains(id) => reject
              // An expired access token must still allow refresh, which checks ownership in SQL.
              case _ => app.run(req)
    }
