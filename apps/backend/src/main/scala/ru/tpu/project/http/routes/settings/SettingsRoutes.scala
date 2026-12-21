package ru.tpu.project.http.routes.settings

import cats.effect.Async
import cats.syntax.all.*
import io.circe.generic.auto.*
import org.http4s.HttpRoutes
import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.settings.ModerationMode
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.settings.ModerationModeResponse
import ru.tpu.project.core.service.settings.SettingsService
import ru.tpu.project.core.service.settings.UpdateModerationModeRequest
import ru.tpu.project.http.common.TapirCommon.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir
import ru.tpu.project.http.routes.settings.SettingsErrors.getSettingErrorOutput
import ru.tpu.project.http.routes.settings.SettingsErrors.setSettingErrorOutput

object SettingsRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val getModerationModeEndpoint = endpoint.get
    .in("admin" / "settings" / "moderation-mode")
    .out(jsonBody[ModerationModeResponse].description("Текущий режим модерации (KPP или INSPECTION)"))
    .errorOut(getSettingErrorOutput)

  private val setModerationModeEndpoint = endpoint.put
    .in("admin" / "settings" / "moderation-mode")
    .in(jsonBody[UpdateModerationModeRequest].description("Новый режим модерации"))
    .out(statusCode(StatusCode.NoContent).description("Режим модерации успешно обновлен"))
    .errorOut(setSettingErrorOutput)

  def authedEndpoints: List[AnyEndpoint] =
    List(getModerationModeEndpoint, setModerationModeEndpoint).map(_.tag("settings"))

  def routes[F[_]: Async](
    settingsService: SettingsService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val getModeServer = getModerationModeEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { _ => _ =>
        settingsService.getModerationMode.map(m => ModerationModeResponse(m)).value.map(_.leftMap(appErrorToTapir))
      }

    val setModeServer = setModerationModeEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => req =>
        settingsService.setModerationMode(userId, req.mode).value.map(_.leftMap(appErrorToTapir))
      }

    serverInterpreter[F].toRoutes(List(getModeServer, setModeServer))
