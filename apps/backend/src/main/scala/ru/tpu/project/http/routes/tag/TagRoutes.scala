package ru.tpu.project.http.routes.tag
import _root_.ru.tpu.project.core.domain.project.tag.ProjectTag
import _root_.ru.tpu.project.core.domain.project.tag.ProjectTagId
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
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.tag.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware

object TagRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val findTagsEndpoint = endpoint.get
    .in("tags")
    .out(jsonBody[List[TagGroupWithTagsResponse]])
    .errorOut(TagErrors.getTagErrorOutput)

  private val findTagByIdEndpoint = endpoint.get
    .in("tags" / path[String]("tagId"))
    .out(jsonBody[ProjectTag])
    .errorOut(TagErrors.getTagErrorOutput)

  private val createTagEndpoint = endpoint.post
    .in("tags")
    .in(jsonBody[CreateTagRequest].description("Данные для создания тега"))
    .out(jsonBody[CreateTagResponse].description("Созданный тег"))
    .errorOut(TagErrors.modifyTagErrorOutput)

  private val updateTagEndpoint = endpoint.put
    .in("tags" / path[String]("tagId"))
    .in(jsonBody[UpdateTagRequest].description("Данные для обновления тега"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(TagErrors.modifyTagErrorOutput)

  private val deleteTagEndpoint = endpoint.delete
    .in("tags" / path[String]("tagId"))
    .out(statusCode(sttp.model.StatusCode.NoContent))
    .errorOut(TagErrors.modifyTagErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findTagsEndpoint, findTagByIdEndpoint).map(_.tag("tags"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createTagEndpoint, updateTagEndpoint, deleteTagEndpoint).map(_.tag("tags"))

  def routes[F[_]: Async](
    tagService: TagService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =

    val findTagsServer = findTagsEndpoint.serverLogic { _ =>
      tagService
        .findTags
        .value
        .map(_.leftMap(_.toTapir))
    }

    val findTagByIdServer = findTagByIdEndpoint.serverLogic { tagIdStr =>
      val tagId = ProjectTagId.unsafe(tagIdStr)
      tagService
        .findTag(tagId)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val createTagServer = createTagEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => payload =>
        tagService.createTag(userId, payload).value.map(_.leftMap(_.toTapir))
      }

    val updateTagServer = updateTagEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (tagIdStr: String, payload: UpdateTagRequest) =>
        val tagId = ProjectTagId.unsafe(tagIdStr)
        tagService
          .updateTag(userId, payload.copy(tagId = tagId))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteTagServer = deleteTagEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => tagIdStr =>
        val tagId = ProjectTagId.unsafe(tagIdStr)
        tagService
          .deleteTag(userId, tagId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    Http4sServerInterpreter[F]().toRoutes(List(
      findTagsServer,
      findTagByIdServer,
      createTagServer,
      updateTagServer,
      deleteTagServer
    ))
