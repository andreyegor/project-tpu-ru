package ru.tpu.project.http.routes.user

import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.*

object UserErrors:
  private val authorizationFailedExample = ErrorPayload(
    "AUTHORIZATION_FAILED",
    "Access token cookie is missing or invalid. Authorization failed"
  )

  private val userNotFoundExample = ErrorPayload(
    "USER_NOT_FOUND",
    "User not found"
  )

  private val missingCapabilityExample = ErrorPayload(
    "MISSING_CAPABILITY",
    "You do not have sufficient permissions to perform this action"
  )

  private val autoManagedExample = ErrorPayload(
    "AUTO_MANAGED",
    "Role {роль} is managed automatically by the system and cannot be set manually"
  )

  private val insufficientPermissionsExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You do not have permission to manage roles"
  )

  private val adminSuicideExample = ErrorPayload(
    "ADMIN_SUICIDE",
    "You cannot revoke your own administrator capabilities"
  )

  private val invalidReqExample = ErrorPayload(
    "КОД_ПЕНИС",
    "Inappropriate phrase found: ${word}"
  )

  private val unknownRoleExample = ErrorPayload(
    "UNKNOWN_ROLE",
    "Unknown role"
  )

  private val unsupportedRoleExample = ErrorPayload(
    "UNSUPPORTED_ROLE",
    "Unsupported role"
  )

  val getUserErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val updateProfileErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации профиля, пустое тело запроса или недостаточно прав.",
        invalidReqExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.BadRequest
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав на обновление профиля.",
        missingCapabilityExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "MISSING_CAPABILITY"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val getMeErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Отсутствует или недействителен access token. Требуется авторизация.",
        authorizationFailedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTHORIZATION_FAILED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val updateProfileAuthedErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Отсутствует или недействителен access token. Требуется авторизация.",
        authorizationFailedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTHORIZATION_FAILED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации запроса, возможные коды: КОД_ПЕНИС, INVALID_LENGTH",
        invalidReqExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.BadRequest
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав на обновление профиля.",
        missingCapabilityExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "MISSING_CAPABILITY"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val assignRoleErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка назначения роли. Возможные коды: AUTO_MANAGED, INSUFFICIENT_PERMISSIONS, UNKNOWN_ROLE.",
        autoManagedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTO_MANAGED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав для назначения ролей.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Неизвестная роль.",
        unknownRoleExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "UNKNOWN_ROLE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val assignRoleAuthedErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Unauthorized,
        "Отсутствует или недействителен access token. Требуется авторизация.",
        authorizationFailedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTHORIZATION_FAILED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка назначения роли. Возможные коды: AUTO_MANAGED, INSUFFICIENT_PERMISSIONS, UNKNOWN_ROLE.",
        autoManagedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTO_MANAGED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав для назначения ролей.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Неизвестная роль.",
        unknownRoleExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "UNKNOWN_ROLE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val revokeRoleErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка отзыва роли. Возможные коды: ADMIN_SUICIDE, AUTO_MANAGED, INSUFFICIENT_PERMISSIONS, UNSUPPORTED_ROLE.",
        adminSuicideExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "ADMIN_SUICIDE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Роль управляется автоматически и не может быть отозвана вручную.",
        autoManagedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTO_MANAGED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав для управления ролями.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Некорректная роль.",
        unsupportedRoleExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "UNSUPPORTED_ROLE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val revokeRoleAuthedErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Отсутствует или недействителен access token. Требуется авторизация.",
        authorizationFailedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTHORIZATION_FAILED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка отзыва роли. Возможные коды: ADMIN_SUICIDE, AUTO_MANAGED, INSUFFICIENT_PERMISSIONS, UNSUPPORTED_ROLE.",
        adminSuicideExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "ADMIN_SUICIDE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Роль управляется автоматически и не может быть отозвана вручную.",
        autoManagedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTO_MANAGED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Недостаточно прав для управления ролями.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Некорректная роль.",
        unsupportedRoleExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "UNSUPPORTED_ROLE"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Пользователь не найден.",
        userNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
