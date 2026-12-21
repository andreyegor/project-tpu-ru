package ru.tpu.project.http.routes.projectRoleType

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object ProjectRoleTypeErrors:

  private val roleTypeNotFoundExample = ErrorPayload(
    "ROLE_TYPE_NOT_FOUND",
    "Project role type not found"
  )

  private val insufficientPermissionsExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You do not have permission to manage project role types"
  )

  private val invalidReqExample = ErrorPayload(
    "INVALID_REQ",
    "Invalid request body or validation failed"
  )

  // Ошибки для POST, PUT, DELETE
  val modifyRoleTypeErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на управление типами ролей. Нужна роль с CanManageProjectRoleTypes.",
        insufficientPermissionsExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INSUFFICIENT_PERMISSIONS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Тип роли не найден.",
        roleTypeNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "ROLE_TYPE_NOT_FOUND"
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
