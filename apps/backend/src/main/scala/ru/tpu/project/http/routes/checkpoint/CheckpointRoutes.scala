package ru.tpu.project.http.routes.checkpoint

import cats.effect.Async
import cats.syntax.all.*
import io.circe.generic.auto.deriveDecoder
import io.circe.generic.auto.deriveEncoder
import org.http4s.HttpRoutes
import sttp.tapir.*
import sttp.tapir.generic.auto.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.checkpoint.CheckpointListResponse
import ru.tpu.project.core.service.checkpoint.CheckpointService
import ru.tpu.project.core.service.checkpoint.CreateCheckpointResponse
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.routes.checkpoint.CheckpointErrors.checkpointErrorOutput

case class CreateCheckpointPayload(
  checkpoints: List[ProjectCheckpoint]
)

case class UpdateCheckpointPayload(
  checkpoints: List[ProjectCheckpoint]
)

object CheckpointRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val listCheckpointsEndpoint = endpoint.get
    .in("projects" / "checkpoints")
    .in(query[Int]("offset").description("Offset for pagination"))
    .in(query[Int]("limit").description("Limit for pagination"))
    .out(jsonBody[CheckpointListResponse])
    .errorOut(checkpointErrorOutput)

  private val getCheckpointEndpoint = endpoint.get
    .in("projects" / "checkpoints" / path[String]("checkpointId"))
    .out(jsonBody[ProjectCheckpoints])
    .errorOut(checkpointErrorOutput)

  private val getCurrentCheckpointEndpoint = endpoint.get
    .in("projects" / "checkpoints" / "current")
    .out(jsonBody[ProjectCheckpoints])
    .errorOut(checkpointErrorOutput)

  private val createCheckpointEndpoint = endpoint.post
    .in("projects" / "checkpoints")
    .in(jsonBody[CreateCheckpointPayload].description("Чекпоинты для создания"))
    .out(jsonBody[CreateCheckpointResponse].description("ID созданного набора чекпоинтов"))
    .errorOut(checkpointErrorOutput)

  private val updateCheckpointEndpoint = endpoint.put
    .in("projects" / "checkpoints" / path[String]("checkpointId"))
    .in(jsonBody[UpdateCheckpointPayload].description("Чекпоинты для обновления"))
    .out(jsonBody[Int])
    .errorOut(checkpointErrorOutput)

  private val deleteCheckpointEndpoint = endpoint.delete
    .in("projects" / "checkpoints" / path[String]("checkpointId"))
    .out(jsonBody[Int])
    .errorOut(checkpointErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(getCheckpointEndpoint, getCurrentCheckpointEndpoint).map(_.tag("checkpoint"))

  def authedEndpoints: List[AnyEndpoint] =
    List(
      listCheckpointsEndpoint,
      createCheckpointEndpoint,
      updateCheckpointEndpoint,
      deleteCheckpointEndpoint
    ).map(_.tag("checkpoint"))

  def public[F[_]: Async](checkpointService: CheckpointService[F]): HttpRoutes[F] =
    val getCheckpointServer = getCheckpointEndpoint
      .serverLogic { checkpointIdStr =>
        val checkpointId = ProjectCheckpointId.unsafe(checkpointIdStr)
        checkpointService
          .get(checkpointId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val getCurrentCheckpointServer = getCurrentCheckpointEndpoint
      .serverLogic(_ => checkpointService.getCurrent.value.map(_.leftMap(_.toTapir)))

    serverInterpreter[F].toRoutes(List(getCurrentCheckpointServer, getCheckpointServer))

  def authed[F[_]: Async](
    checkpointService: CheckpointService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val listCheckpointsServer = listCheckpointsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (offset, limit) =>
        checkpointService
          .findAll(userId, offset, limit)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val createCheckpointServer = createCheckpointEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        checkpointService
          .create(userId, payload.checkpoints)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val updateCheckpointServer = updateCheckpointEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (checkpointIdStr, payload) =>
        val checkpointId = ProjectCheckpointId.unsafe(checkpointIdStr)
        checkpointService
          .update(userId, checkpointId, payload.checkpoints)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteCheckpointServer = deleteCheckpointEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => checkpointIdStr =>
        val checkpointId = ProjectCheckpointId.unsafe(checkpointIdStr)
        checkpointService
          .delete(userId, checkpointId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    serverInterpreter[F].toRoutes(
      List(listCheckpointsServer, createCheckpointServer,
        updateCheckpointServer, deleteCheckpointServer)
    )

  def routes[F[_]: Async](
    checkpointService: CheckpointService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    public(checkpointService) <+> authed(checkpointService, tokensBuilder)
