package ru.tpu.project.http.routes.complaint

import cats.effect.Async
import cats.syntax.all.*
import io.circe.generic.auto.*
import org.http4s.HttpRoutes
import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.complaint.*
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.complaint.ComplaintSearchResponse
import ru.tpu.project.core.service.complaint.ComplaintService
import ru.tpu.project.core.service.complaint.FileComplaintRequest
import ru.tpu.project.core.service.complaint.FileComplaintResponse
import ru.tpu.project.core.service.complaint.ResolveComplaintRequest
import ru.tpu.project.http.common.TapirCommon.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir
import ru.tpu.project.http.routes.complaint.ComplaintErrors.getComplaintErrorOutput

object ComplaintRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val fileComplaintEndpoint = endpoint.post
    .in("complaints")
    .in(jsonBody[FileComplaintRequest].description("Жалоба на профиль студента"))
    .out(jsonBody[FileComplaintResponse].description("ID зарегистрированной жалобы"))
    .errorOut(getComplaintErrorOutput)

  private val getPendingComplaintsEndpoint = endpoint.get
    .in("moderation" / "complaints")
    .in(query[Int]("offset").default(0))
    .in(query[Int]("limit").default(20))
    .out(jsonBody[ComplaintSearchResponse].description("Список ожидающих рассмотрения жалоб"))
    .errorOut(getComplaintErrorOutput)

  private val resolveComplaintEndpoint = endpoint.put
    .in("moderation" / "complaints" / path[ComplaintId]("id"))
    .in(jsonBody[ResolveComplaintRequest].description("Решение модератора по жалобе"))
    .out(statusCode(StatusCode.NoContent).description("Жалоба обработана"))
    .errorOut(getComplaintErrorOutput)

  def authedEndpoints: List[AnyEndpoint] =
    List(fileComplaintEndpoint, getPendingComplaintsEndpoint, resolveComplaintEndpoint).map(_.tag("complaint"))

  def routes[F[_]: Async](
    complaintService: ComplaintService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val fileComplaintServer = fileComplaintEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { reporterId => req =>
        complaintService.fileComplaint(reporterId, req.targetUserId, req.reason)
          .map(id => FileComplaintResponse(id))
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val getPendingServer = getPendingComplaintsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { moderatorId => (offset, limit) =>
        complaintService.getPendingComplaints(moderatorId, offset, limit)
          .map((items, total) => ComplaintSearchResponse(items, total, offset, limit))
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val resolveServer = resolveComplaintEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { moderatorId => (id, req) =>
        complaintService.resolveComplaint(moderatorId, id, req.status)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    serverInterpreter[F].toRoutes(List(fileComplaintServer, getPendingServer, resolveServer))
