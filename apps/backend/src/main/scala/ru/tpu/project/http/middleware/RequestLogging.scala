package ru.tpu.project.http.middleware

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.HttpApp
import org.http4s.server.middleware.ResponseTiming
import org.typelevel.log4cats.Logger

/** Do not log query strings, cookies, request bodies or raw upstream exceptions. */
object RequestLogging:
  def apply[F[_]: Async](app: HttpApp[F])(using logger: Logger[F]): HttpApp[F] =
    ResponseTiming(HttpApp[F] { request =>
      val label = s"${request.method} ${request.uri.path}"
      app.run(request)
        .flatTap(response => logger.info(s"$label ${response.status.code}"))
        .onError { case e => logger.error(s"$label failed: ${e.getClass.getSimpleName}") }
    })
