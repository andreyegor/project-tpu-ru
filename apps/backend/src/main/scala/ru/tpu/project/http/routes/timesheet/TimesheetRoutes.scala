package ru.tpu.project.http.routes.timesheet

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.HttpRoutes
import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.SprintId
import ru.tpu.project.core.domain.project.sprint.dto.*
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.timesheet.TimesheetService
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir

object TimesheetRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val timesheetErrorOutput = statusCode.and(jsonBody[ErrorPayload])

  // GET /api/projects/{projectId}/sprints/{sprintId}/grading-status
  private val getGradingStatusEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "sprints" / path[SprintId]("sprintId") / "grading-status")
    .out(jsonBody[SprintGradingStatusResponse].description("Матрица оценивания студентов за спринт"))
    .errorOut(timesheetErrorOutput)

  // GET /api/projects/{projectId}/timesheet/summary
  private val getProjectTimesheetSummaryEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "timesheet" / "summary")
    .out(jsonBody[ProjectTimesheetSummaryResponse].description("Сводная ведомость часов студентов по всем спринтам проекта"))
    .errorOut(timesheetErrorOutput)

  // POST /api/projects/{projectId}/sprints/{sprintId}/hours
  private val submitSprintHoursEndpoint = endpoint.post
    .in("projects" / path[ProjectId]("projectId") / "sprints" / path[SprintId]("sprintId") / "hours")
    .in(jsonBody[SubmitSprintHoursPayload].description("Пакетная передача часов студентов за недели спринта"))
    .out(statusCode(StatusCode.NoContent).description("Часы успешно сохранены"))
    .errorOut(timesheetErrorOutput)

  // POST /api/admin/projects/{projectId}/unblock
  private val unblockProjectEndpoint = endpoint.post
    .in("admin" / "projects" / path[ProjectId]("projectId") / "unblock")
    .out(statusCode(StatusCode.NoContent).description("Проект успешно временно разблокирован"))
    .errorOut(timesheetErrorOutput)

  def authedEndpoints: List[AnyEndpoint] =
    List(
      getGradingStatusEndpoint,
      getProjectTimesheetSummaryEndpoint,
      submitSprintHoursEndpoint,
      unblockProjectEndpoint
    ).map(_.tag("timesheet"))

  def routes[F[_]: Async](
    timesheetService: TimesheetService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val statusServer = getGradingStatusEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (projectId, sprintId) =>
        timesheetService.getGradingStatus(projectId, sprintId, userId).value.map(_.leftMap(appErrorToTapir))
      }

    val summaryServer = getProjectTimesheetSummaryEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => projectId =>
        timesheetService.getProjectTimesheetSummary(projectId, userId).value.map(_.leftMap(appErrorToTapir))
      }

    val submitHoursServer = submitSprintHoursEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (projectId, sprintId, payload) =>
        timesheetService
          .submitSprintHours(projectId, sprintId, payload, userId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val unblockServer = unblockProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => projectId =>
        timesheetService
          .unblockProject(projectId, userId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    serverInterpreter[F].toRoutes(List(statusServer, summaryServer, submitHoursServer, unblockServer))
