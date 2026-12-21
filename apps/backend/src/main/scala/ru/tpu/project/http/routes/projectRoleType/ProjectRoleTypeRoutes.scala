package ru.tpu.project.http.routes.projectRoleType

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
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.projectRoleType.CreateProjectRoleTypeRequest
import ru.tpu.project.core.service.projectRoleType.CreateProjectRoleTypeResponse
import ru.tpu.project.core.service.projectRoleType.ProjectRoleTypeService
import ru.tpu.project.core.service.projectRoleType.UpdateProjectRoleTypeRequest
import ru.tpu.project.http.middleware.AuthenticationMiddleware

object ProjectRoleTypeRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val findRoleTypesEndpoint = endpoint.get
    .in("role-types")
    .out(jsonBody[List[ProjectRoleType]])
    .errorOut(ProjectRoleTypeErrors.modifyRoleTypeErrorOutput)

  private val createRoleTypeEndpoint = endpoint.post
    .in("role-types")
    .in(jsonBody[CreateProjectRoleTypeRequest].description("Данные для создания типа роли"))
    .out(jsonBody[CreateProjectRoleTypeResponse].description("Созданный тип роли"))
    .errorOut(ProjectRoleTypeErrors.modifyRoleTypeErrorOutput)

  private val updateRoleTypeEndpoint = endpoint.put
    .in("role-types" / path[String]("roleTypeId"))
    .in(jsonBody[UpdateProjectRoleTypeRequest].description("Данные для обновления типа роли"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(ProjectRoleTypeErrors.modifyRoleTypeErrorOutput)

  private val deleteRoleTypeEndpoint = endpoint.delete
    .in("role-types" / path[String]("roleTypeId"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(ProjectRoleTypeErrors.modifyRoleTypeErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findRoleTypesEndpoint).map(_.tag("role-types"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createRoleTypeEndpoint, updateRoleTypeEndpoint, deleteRoleTypeEndpoint).map(_.tag("role-types"))

  def routes[F[_]: Async](
    projectRoleTypeService: ProjectRoleTypeService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val findRoleTypesServer = findRoleTypesEndpoint.serverLogic { _ =>
      projectRoleTypeService
        .findAll()
        .value
        .map(_.leftMap(_.toTapir))
    }

    val createRoleTypeServer = createRoleTypeEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        projectRoleTypeService
          .createRoleType(userId, payload)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val updateRoleTypeServer = updateRoleTypeEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (roleTypeIdStr: String, payload: UpdateProjectRoleTypeRequest) =>
        val roleTypeId = ProjectRoleTypeId.unsafe(roleTypeIdStr)
        projectRoleTypeService
          .updateRoleType(userId, payload.copy(id = roleTypeId))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteRoleTypeServer = deleteRoleTypeEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => roleTypeIdStr =>
        val roleTypeId = ProjectRoleTypeId.unsafe(roleTypeIdStr)
        projectRoleTypeService
          .deleteRoleType(userId, roleTypeId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    Http4sServerInterpreter[F]().toRoutes(List(
      findRoleTypesServer,
      createRoleTypeServer,
      updateRoleTypeServer,
      deleteRoleTypeServer
    ))
