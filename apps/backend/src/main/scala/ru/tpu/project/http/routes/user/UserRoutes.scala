package ru.tpu.project.http.routes.user

import cats.effect.Async
import cats.syntax.all.*
import io.circe.Decoder
import io.circe.generic.auto.*
import org.http4s.*
import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.AnyEndpoint
import sttp.tapir.generic.auto.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMessengersPatch
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.curator.Curator
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.moderator.Moderator
import ru.tpu.project.core.domain.user.roles.roop.Roop
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.teacher.Teacher
import ru.tpu.project.core.service.user.RoleResponseUpdate
import ru.tpu.project.core.service.user.RoleResponseUpdate.*
import ru.tpu.project.core.service.user.UpdateProfileMetaRequest
import ru.tpu.project.core.service.user.UpdateProfilePictureRequest
import ru.tpu.project.core.service.user.UserResponse
import ru.tpu.project.core.service.user.UserService
import ru.tpu.project.http.common.TapirCommon.*
import ru.tpu.project.http.middleware.AuthenticationMiddleware

import UserErrors.assignRoleAuthedErrorOutput
import UserErrors.getMeErrorOutput
import UserErrors.getUserErrorOutput
import UserErrors.revokeRoleAuthedErrorOutput
import UserErrors.updateProfileAuthedErrorOutput

object UserRoutes:
  private val accessCookieInput =
    cookie[Option[SessionAccessToken]]("accessToken")

  private val getUserByIdPublicEndpoint = endpoint.get
    .in("users")
    .in(path[Int]("targetId"))
    .out(jsonBody[UserResponse].description("Профиль пользователя. Поле roles содержит структуры разных ролей."))
    .errorOut(getUserErrorOutput)

  private val searchUserPublicEndpoint = endpoint.get
    .in("users")
    .in(query[Int]("offset").default(0).validate(Validator.min(0)))
    .in(query[Int]("limit").default(20).validate(Validator.inRange(1, 50)))
    .in(query[Option[String]]("query"))
    .out(jsonBody[ru.tpu.project.core.service.user.FindUserCardResponse].description("Список карточек пользователей"))
    .errorOut(getUserErrorOutput)

  private val getMeAuthedEndpoint = endpoint.get
    .in("users")
    .in("me")
    .out(jsonBody[UserResponse].description("Профиль текущего пользователя. Поле roles содержит структуры разных ролей."))
    .errorOut(getMeErrorOutput)

  private given Schema[UserMessengersPatch] = Schema.derived[UserMessengersPatch]
    .modify(_.telegram)(_.nullable)
    .modify(_.vk)(_.nullable)

  private given Schema[UpdateProfileMetaRequest] = Schema.derived[UpdateProfileMetaRequest]
    .modify(_.portfolioLink)(_.nullable)

  private val updateProfileAuthedEndpoint = endpoint.patch
    .in("users")
    .in("me")
    .in(jsonBody[UpdateProfileMetaRequest].description("Поля профиля для частичного обновления"))
    .out(statusCode(StatusCode.Ok).description("Профиль обновлен"))
    .errorOut(updateProfileAuthedErrorOutput)

  private val updateProfilePictureAuthedEndpoint = endpoint.put
    .in("users")
    .in("me")
    .in("profilePicture")
    .in(jsonBody[UpdateProfilePictureRequest].description(
      "URL кастомного аватара (например, из POST /files/upload). После установки аватар перестаёт синхронизироваться c API университета. null очищает аватар."
    ))
    .out(statusCode(StatusCode.Ok).description("Аватар обновлен"))
    .errorOut(updateProfileAuthedErrorOutput)

  private val assignRoleAuthedEndpoint = endpoint.put
    .in("users")
    .in(path[Int]("targetId"))
    .in("roles")
    .in(path[String]("roleName"))
    .in(jsonBody[io.circe.Json])
    .out(statusCode(StatusCode.NoContent).description("Роль назначена"))
    .errorOut(assignRoleAuthedErrorOutput)

  private val revokeRoleAuthedEndpoint = endpoint.delete
    .in("users")
    .in(path[Int]("targetId"))
    .in("roles")
    .in(path[String]("roleName"))
    .out(statusCode(StatusCode.NoContent).description("Роль отозвана"))
    .errorOut(revokeRoleAuthedErrorOutput)

  def authedEndpoints: List[AnyEndpoint] =
    List(
      getMeAuthedEndpoint,
      updateProfileAuthedEndpoint,
      updateProfilePictureAuthedEndpoint,
      assignRoleAuthedEndpoint,
      revokeRoleAuthedEndpoint
    ).map(_.tag("user"))

  def publicEndpoints: List[AnyEndpoint] =
    List(getUserByIdPublicEndpoint, searchUserPublicEndpoint).map(_.tag("user"))

  def routes[F[_]: Async](
    userService: UserService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val getUserPublicServer = getUserByIdPublicEndpoint.serverLogic: (userId: Int) =>
      userService
        .getUserProfile(UserId(userId))
        .value
        .map(_.leftMap(_.toTapir))

    val getMeServer = getMeAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { userId => (_: Unit) =>
        userService
          .getUserProfile(userId)
          .value
          .map(_.leftMap(_.toTapir))

      }

    val updateProfileServer = updateProfileAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { userId => (payload: UpdateProfileMetaRequest) =>
        userService
          .updateProfileMeta(userId, payload)
          .value
          .map(_.leftMap(_.toTapir))

      }

    val updateProfilePictureServer = updateProfilePictureAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { userId => (payload: UpdateProfilePictureRequest) =>
        userService
          .updateProfilePicture(userId, payload.profilePicture)
          .value
          .map(_.leftMap(_.toTapir))

      }

    val assignRoleServer = assignRoleAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { userId => input =>
        val (targetId, roleNameStr, rawJson) = input
        Role.fromName(roleNameStr) match
          case None =>
            Left(ValidationError.Invalid("UNKNOWN_ROLE", "Unknown role").toTapir).pure[F]
          case Some(roleObj) =>
            val role: Either[ValidationError, Role] = roleObj match
              case Mentor => Right(Mentor(UserId(targetId)))
              case Admin => Right(Admin(UserId(targetId)))
              case Curator => Right(Curator(UserId(targetId)))
              case Default => Right(Default(UserId(targetId)))
              case Moderator => Right(Moderator(UserId(targetId)))
              case Roop => Right(Roop(UserId(targetId)))
              case Teacher => Right(Teacher(UserId(targetId)))
              case Student =>
                rawJson.as[StudentUseCase].leftMap(_ =>
                  ValidationError.Invalid("INVALID_BODY", "Student requires course, school, meta")
                ).map(s => Student(UserId(targetId), s.course, s.school, s.meta))
            role match
              case Left(err) => Left(err.toTapir).pure[F]
              case Right(r) => userService.assignRole(userId, r).value.map(_.leftMap(_.toTapir))
      }

    val revokeRoleServer = revokeRoleAuthedEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { userId => (input: (Int, String)) =>
        val (targetId, roleNameStr) = input
        Role.fromName(roleNameStr) match
          case None =>
            Left(ValidationError.Invalid("UNKNOWN_ROLE", "Unknown role").toTapir).pure[F]
          case Some(roleObj) =>
            userService
              .revokeRole(userId, UserId(targetId), roleObj)
              .value
              .map(_.leftMap(_.toTapir))

      }

    val searchUserPublicServer = searchUserPublicEndpoint.serverLogic: (offset: Int, limit: Int, query: Option[String]) =>
      userService
        .findUsersCards(query, offset, limit)
        .value
        .map(_.leftMap(_.toTapir))

    serverInterpreter[F].toRoutes(
      List(getMeServer, updateProfileServer, updateProfilePictureServer, getUserPublicServer, assignRoleServer, revokeRoleServer, searchUserPublicServer)
    )
