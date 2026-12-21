package ru.tpu.project.http.routes.tag

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object TagErrors:

  private val tagNotFoundExample = ErrorPayload(
    "TAG_NOT_FOUND",
    "Tag not found"
  )

  private val insufficientPermissionsExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You do not have permission to edit tags"
  )

  private val invalidReqExample = ErrorPayload(
    "INVALID_REQ",
    "Invalid request body or validation failed"
  )

  private val groupConflictExample = ErrorPayload(
    "CONFLICT",
    "A non-empty tag group cannot be deleted"
  )

  // Ошибки для GET /tags/{id}
  val getTagErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Тег не найден.",
        tagNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "TAG_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  // для POST, PUT, DELETE
  val modifyTagErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Conflict,
        "A non-empty tag group cannot be deleted",
        groupConflictExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "CONFLICT"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на управление тегами. Нужна роль с CanEditTags.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Тег не найден.",
        tagNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "TAG_NOT_FOUND"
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
