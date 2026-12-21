package ru.tpu.project.http.routes.platform

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object PlatformErrors:

  private val platformNotFoundExample = ErrorPayload(
    "PLATFORM_NOT_FOUND",
    "Platform not found"
  )

  private val insufficientPermissionsExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You do not have permission to edit platforms"
  )

  private val invalidReqExample = ErrorPayload(
    "INVALID_REQ",
    "Invalid request body or validation failed"
  )

  private val conflictExample = ErrorPayload(
    "CONFLICT",
    "A platform in use by a project cannot be deleted"
  )

  // Ошибки для GET /platforms/{id}
  val getPlatformErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Платформа не найдена.",
        platformNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PLATFORM_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  // для POST, PUT, DELETE
  val modifyPlatformErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Conflict,
        "A platform in use by a project cannot be deleted",
        conflictExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "CONFLICT"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на управление платформами. Нужна роль с CanEditPlatforms.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Платформа не найдена.",
        platformNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PLATFORM_NOT_FOUND"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации запроса.",
        invalidReqExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INVALID_REQ"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
