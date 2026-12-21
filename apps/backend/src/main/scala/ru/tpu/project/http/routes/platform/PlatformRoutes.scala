package ru.tpu.project.http.routes.platform

import cats.effect.Async
import cats.implicits.*
import org.http4s.HttpRoutes
import sttp.tapir.*
import sttp.tapir.AnyEndpoint
import sttp.tapir.endpoint
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.path
import sttp.tapir.server.http4s.Http4sServerInterpreter

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.platform.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware

object PlatformRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val findPlatformsEndpoint = endpoint.get
    .in("platforms")
    .in(query[Option[PlatformCategory]]("category").description("Фильтр по категории платформ"))
    .out(jsonBody[List[PlatformCategoryWithPlatformsResponse]])
    .errorOut(PlatformErrors.getPlatformErrorOutput)

  private val findPlatformByIdEndpoint = endpoint.get
    .in("platforms" / path[String]("platformId"))
    .out(jsonBody[Platform])
    .errorOut(PlatformErrors.getPlatformErrorOutput)

  private val createPlatformEndpoint = endpoint.post
    .in("platforms")
    .in(jsonBody[CreatePlatformRequest].description("Данные для создания платформы"))
    .out(jsonBody[CreatePlatformResponse].description("Созданная платформа"))
    .errorOut(PlatformErrors.modifyPlatformErrorOutput)

  private val updatePlatformEndpoint = endpoint.put
    .in("platforms" / path[String]("platformId"))
    .in(jsonBody[UpdatePlatformRequest].description("Данные для обновления платформы"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(PlatformErrors.modifyPlatformErrorOutput)

  private val deletePlatformEndpoint = endpoint.delete
    .in("platforms" / path[String]("platformId"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(PlatformErrors.modifyPlatformErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findPlatformsEndpoint, findPlatformByIdEndpoint).map(_.tag("platforms"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createPlatformEndpoint, updatePlatformEndpoint, deletePlatformEndpoint).map(_.tag("platforms"))

  def routes[F[_]: Async](
    platformService: PlatformService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val findPlatformsServer = findPlatformsEndpoint.serverLogic { category =>
      platformService
        .findPlatforms(category)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val findPlatformByIdServer = findPlatformByIdEndpoint.serverLogic { platformIdStr =>
      val platformId = PlatformId.unsafe(platformIdStr)
      platformService
        .findPlatform(platformId)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val createPlatformServer = createPlatformEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        platformService.createPlatform(userId, payload).value.map(_.leftMap(_.toTapir))
      }

    val updatePlatformServer = updatePlatformEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (platformIdStr: String, payload: UpdatePlatformRequest) =>
        val platformId = PlatformId.unsafe(platformIdStr)
        platformService
          .updatePlatform(userId, payload.copy(platformId = platformId))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deletePlatformServer = deletePlatformEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => platformIdStr =>
        val platformId = PlatformId.unsafe(platformIdStr)
        platformService
          .deletePlatform(userId, platformId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    Http4sServerInterpreter[F]().toRoutes(List(
      findPlatformsServer,
      findPlatformByIdServer,
      createPlatformServer,
      updatePlatformServer,
      deletePlatformServer
    ))
