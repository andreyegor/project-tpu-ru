package ru.tpu.project.app.run.prod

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
import ru.tpu.project.http.middleware.RequestLogging

import scala.concurrent.duration.*

object HttpAppBuilder:
  def build[F[_]: Async](
    modules: Modules[F]
  )(using
    L: Logger[F]
  ): F[HttpApp[F]] =

    val base = java.net.URI.create(modules.publicBaseUrl)
    require(base.getScheme == "https" && Set("project.tpu.ru", "project.red.tpu.ru").contains(base.getHost), "Invalid production PUBLIC_BASE_URL")
    val allowedOrigins = Set(
      Origin.Host(Uri.Scheme.https, Uri.RegName(base.getHost)),
      Origin.Host(Uri.Scheme.https, Uri.RegName(s"adm.${base.getHost}"))
    )

    val corsMiddleware = CORS.policy
      .withAllowOriginHost(allowedOrigins)
      .withAllowCredentials(true)
      .withMaxAge(1.day)

    val routes = Routes.make(modules)
    val baseApp =
      corsMiddleware(Router("/api" -> routes)).orNotFound
    val limited = EntityLimiter.httpApp(RequestLogging(baseApp), maxUploadBytes)
    HttpApp[F] { req =>
      limited.run(req).handleErrorWith:
        case EntityLimiter.EntityTooLarge(_) =>
          Response[F](Status.PayloadTooLarge)
            .withEntity(ErrorPayload("PAYLOAD_TOO_LARGE", s"Payload exceeds ${maxUploadBytes / 1024 / 1024} MB limit"))
            .pure[F]
    }.pure[F]

  private val maxUploadBytes = 6L * 1024 * 1024
