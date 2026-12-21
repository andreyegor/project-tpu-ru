package ru.tpu.project.http.routes.skills

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.HttpRoutes
import sttp.tapir.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.skill.*
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.skill.*
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.routes.skills.SkillsErrors.*

object SkillsRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val findSkillsEndpoint = endpoint.get
    .in("skills")
    .in(query[String]("query").description("Поисковый запрос").default(""))
    .in(query[Option[ProjectRoleTypeId]]("roleType").description("Фильтр по типу роли"))
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит результатов").default(10))
    .out(jsonBody[List[Skill]])
    .errorOut(findSkillsErrorOutput)

  private val findSkillByIdEndpoint = endpoint.get
    .in("skills" / path[String]("skillId"))
    .out(jsonBody[Skill])
    .errorOut(getSkillErrorOutput)

  private val createSkillEndpoint = endpoint.post
    .in("skills")
    .in(jsonBody[CreateSkillPayload].description("Данные для создания скилла"))
    .out(jsonBody[CreateSkillOutputPayload].description("Id cозданного скилла"))
    .errorOut(createSkillErrorOutput)

  private val updateSkillEndpoint = endpoint.put
    .in("skills" / path[String]("skillId"))
    .in(jsonBody[UpdateSkillPayload].description("Данные для обновления скилла"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(updateSkillErrorOutput)

  private val deleteSkillEndpoint = endpoint.delete
    .in("skills" / path[String]("skillId"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(deleteSkillErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findSkillsEndpoint, findSkillByIdEndpoint).map(_.tag("skills"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createSkillEndpoint, updateSkillEndpoint, deleteSkillEndpoint).map(_.tag("skills"))

  def routes[F[_]: Async](
    skillsService: SkillsService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val findSkillsServer = findSkillsEndpoint.serverLogic { case (query, roleType, offset, limit) =>
      skillsService
        .findSkills(query, roleType, offset, limit)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val findSkillByIdServer = findSkillByIdEndpoint.serverLogic { skillIdStr =>
      val skillId = SkillId.unsafe(skillIdStr)
      skillsService
        .findSkill(skillId)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val createSkillServer = createSkillEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        (for {
          res <- skillsService.createSkill(userId, payload)
        } yield res).value.map(_.leftMap(_.toTapir))
      }

    val updateSkillServer = updateSkillEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (skillIdStr, payload) =>
        val skillId = SkillId.unsafe(skillIdStr)
        skillsService
          .updateSkill(userId, payload.copy(skillId = skillId))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteSkillServer = deleteSkillEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => skillIdStr =>
        val skillId = SkillId.unsafe(skillIdStr)
        skillsService
          .deleteSkill(userId, skillId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    serverInterpreter[F].toRoutes(List(
      findSkillsServer,
      findSkillByIdServer,
      createSkillServer,
      updateSkillServer,
      deleteSkillServer
    ))

  @deprecated("Use routes() instead - returns combined public+authed routes", "")
  def public[F[_]: Async](skillsService: SkillsService[F]): HttpRoutes[F] =
    val findSkillsServer = findSkillsEndpoint.serverLogic { case (query, roleType, offset, limit) =>
      skillsService
        .findSkills(query, roleType, offset, limit)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val findSkillByIdServer = findSkillByIdEndpoint.serverLogic { skillIdStr =>
      val skillId = SkillId.unsafe(skillIdStr)
      skillsService
        .findSkill(skillId)
        .value
        .map(_.leftMap(_.toTapir))
    }

    serverInterpreter[F].toRoutes(List(findSkillsServer, findSkillByIdServer))
