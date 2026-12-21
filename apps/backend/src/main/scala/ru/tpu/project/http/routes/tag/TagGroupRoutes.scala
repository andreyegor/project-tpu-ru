package ru.tpu.project.http.routes.tag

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
import ru.tpu.project.core.domain.project.tag.TagGroup
import ru.tpu.project.core.domain.project.tag.TagGroupId
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.tag.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware

object TagGroupRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val findGroupsEndpoint = endpoint.get
    .in("tag-groups")
    .out(jsonBody[List[TagGroup]])
    .errorOut(TagErrors.getTagErrorOutput)

  private val findGroupByIdEndpoint = endpoint.get
    .in("tag-groups" / path[String]("groupId"))
    .out(jsonBody[TagGroup])
    .errorOut(TagErrors.getTagErrorOutput)

  private val createGroupEndpoint = endpoint.post
    .in("tag-groups")
    .in(jsonBody[CreateTagGroupRequest].description("Данные для создания группы тегов"))
    .out(jsonBody[CreateTagGroupResponse].description("Созданная группа тегов"))
    .errorOut(TagErrors.modifyTagErrorOutput)

  private val updateGroupEndpoint = endpoint.put
    .in("tag-groups" / path[String]("groupId"))
    .in(jsonBody[UpdateTagGroupRequest].description("Данные для обновления группы тегов"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(TagErrors.modifyTagErrorOutput)

  private val deleteGroupEndpoint = endpoint.delete
    .in("tag-groups" / path[String]("groupId"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(TagErrors.modifyTagErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findGroupsEndpoint, findGroupByIdEndpoint).map(_.tag("tag-groups"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createGroupEndpoint, updateGroupEndpoint, deleteGroupEndpoint).map(_.tag("tag-groups"))

  def routes[F[_]: Async](
    tagGroupService: TagGroupService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val findGroupsServer = findGroupsEndpoint.serverLogic { _ =>
      tagGroupService
        .findGroups
        .value
        .map(_.leftMap(_.toTapir))
    }

    val findGroupByIdServer = findGroupByIdEndpoint.serverLogic { groupIdStr =>
      val groupId = TagGroupId.unsafe(groupIdStr)
      tagGroupService
        .findGroup(groupId)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val createGroupServer = createGroupEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        tagGroupService.createGroup(userId, payload).value.map(_.leftMap(_.toTapir))
      }

    val updateGroupServer = updateGroupEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (groupIdStr: String, payload: UpdateTagGroupRequest) =>
        val groupId = TagGroupId.unsafe(groupIdStr)
        tagGroupService
          .updateGroup(userId, payload.copy(groupId = groupId))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteGroupServer = deleteGroupEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => groupIdStr =>
        val groupId = TagGroupId.unsafe(groupIdStr)
        tagGroupService
          .deleteGroup(userId, groupId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    Http4sServerInterpreter[F]().toRoutes(List(
      findGroupsServer,
      findGroupByIdServer,
      createGroupServer,
      updateGroupServer,
      deleteGroupServer
    ))
