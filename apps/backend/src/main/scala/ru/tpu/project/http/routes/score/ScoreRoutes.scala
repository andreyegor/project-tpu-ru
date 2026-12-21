package ru.tpu.project.http.routes.score

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.HttpRoutes
import sttp.tapir.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.score.ScoreService
import ru.tpu.project.core.service.score.StudentScoreResponse
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir

object ScoreRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val scoreErrorOutput = statusCode.and(jsonBody[ErrorPayload])

  // GET /api/users/me/scores
  private val getMyScoreEndpoint = endpoint.get
    .in("users" / "me" / "scores")
    .out(jsonBody[StudentScoreResponse].description("Текущий баланс баллов авторизованного пользователя"))
    .errorOut(scoreErrorOutput)

  // GET /api/users/{targetId}/scores
  private val getUserScoreEndpoint = endpoint.get
    .in("users" / path[UserId]("targetId") / "scores")
    .out(jsonBody[StudentScoreResponse].description("Текущий баланс баллов пользователя (доступно самому пользователю или администратору)"))
    .errorOut(scoreErrorOutput)

  def authedEndpoints: List[AnyEndpoint] =
    List(getMyScoreEndpoint, getUserScoreEndpoint).map(_.tag("score"))

  def routes[F[_]: Async](
    scoreService: ScoreService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val myScoreServer = getMyScoreEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (currentUserId: UserId) => _ =>
        scoreService
          .getStudentScore(currentUserId, currentUserId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val userScoreServer = getUserScoreEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (currentUserId: UserId) => (targetUserId: UserId) =>
        scoreService
          .getStudentScore(targetUserId, currentUserId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    serverInterpreter[F].toRoutes(List(myScoreServer, userScoreServer))
