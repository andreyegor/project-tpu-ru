package ru.tpu.project.app.run.dev

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.*
import org.http4s.HttpApp
import org.http4s.headers.Origin
import org.http4s.server.Router
import org.http4s.server.middleware.CORS
import org.http4s.server.middleware.EntityLimiter
import org.typelevel.log4cats.Logger
import ru.tpu.project.app.domain.Modules
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.middleware.GatewayIdentity
import ru.tpu.project.http.middleware.RequestLogging

import scala.concurrent.duration.*

object HttpAppBuilder:
  def build[F[_]: Async](
    modules: Modules[F]
  )(using
    L: Logger[F]
  ): F[HttpApp[F]] =
    val allowedOrigins = Set(
      Origin.Host(Uri.Scheme.https, Uri.RegName("devproject.red.tpu.ru")),
      Origin.Host(Uri.Scheme.https, Uri.RegName("adm.devproject.red.tpu.ru"))
    )

    val corsMiddleware = CORS.policy
      .withAllowOriginHost(allowedOrigins)
      .withAllowCredentials(true)
      .withMaxAge(1.day)

    val routes = Routes.make(modules)
    val httpApp = Router("/api" -> routes).orNotFound
    val checked = GatewayIdentity.checkCookies(modules.securityCookiesProvider, modules.tokensBuilder)(httpApp)
    val baseApp = corsMiddleware(checked)
    val limited = EntityLimiter.httpApp(RequestLogging(baseApp), maxUploadBytes)
    HttpApp[F] { req =>
      limited.run(req).handleErrorWith:
        case EntityLimiter.EntityTooLarge(_) =>
          Response[F](Status.PayloadTooLarge)
            .withEntity(ErrorPayload("FILE_TOO_LARGE", s"File exceeds ${maxUploadBytes / 1024 / 1024} MB limit"))
            .pure[F]
    }.pure[F]

  private val maxUploadBytes = 6L * 1024 * 1024
