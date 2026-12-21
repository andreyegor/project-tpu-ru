package ru.tpu.project.app.run.local

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.*
import org.http4s.HttpApp
import org.http4s.server.Router
import org.http4s.server.middleware.CORS
import org.http4s.server.middleware.EntityLimiter
import org.http4s.server.middleware.ErrorAction
import org.http4s.server.middleware.Logger as Http4sLogger
import org.http4s.server.middleware.RequestId
import org.http4s.server.middleware.ResponseTiming
import org.typelevel.log4cats.Logger
import scala.concurrent.duration.*

import ru.tpu.project.app.domain.Modules
import ru.tpu.project.core.domain.error.ErrorPayload

object HttpAppBuilder:
  def build[F[_]: Async](
    modules: Modules[F]
  )(using
    L: Logger[F]
  ): F[HttpApp[F]] =
    val loopbackHosts = Set("localhost", "127.0.0.1", "::1")
    val corsMiddleware = CORS.policy
      .withAllowOriginHost(origin => loopbackHosts.contains(origin.host.value))
      .withMaxAge(1.day)

    val routes = Routes.make(modules)
    val httpApp = Router("/api" -> routes).orNotFound
    val baseApp = corsMiddleware(httpApp)
    val withLogger: HttpApp[F] = makeLoggedApp(baseApp)

    val limited = EntityLimiter.httpApp(withLogger, maxUploadBytes)
    HttpApp[F] { req =>
      limited.run(req).handleErrorWith:
        case EntityLimiter.EntityTooLarge(_) =>
          Response[F](Status.PayloadTooLarge)
            .withEntity(ErrorPayload("FILE_TOO_LARGE", s"File exceeds ${maxUploadBytes / 1024 / 1024} MB limit"))
            .pure[F]
    }.pure[F]

  private val maxUploadBytes = 6L * 1024 * 1024

  private def makeLoggedApp[F[_]: Async](
    baseApp: HttpApp[F]
  )(using
    L: Logger[F]
  ): HttpApp[F] =
    // Переписать на что-то более понятное и подробное
    // val withReqId: HttpApp[F] = RequestId.httpApp(baseApp)

    def logged(includeBody: Boolean): HttpApp[F] =
      Http4sLogger.httpApp(
        logHeaders = false,
        logBody = includeBody,
        logAction = Some((msg: String) => L.info(msg))
      )(baseApp)

    val authLogger = logged(includeBody = false)
    val debugLogger = logged(includeBody = true)
    val withLogger = HttpApp[F]: request =>
      if request.uri.path.renderString.startsWith("/api/auth/") then authLogger.run(request)
      else debugLogger.run(request)

    val withTiming = ResponseTiming.apply(withLogger)

    ErrorAction(
      withTiming,
      (req: Request[F], err: Throwable) =>
        L.error(err)(
          s"Unhandled error for request ${req.method} ${req.uri}, reqId=${req.attributes.lookup(RequestId.requestIdAttrKey).getOrElse("none")}"
        )
    )
