package ru.tpu.project.http.routes.project

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object ProjectErrors:

  private val projectNotFoundExample = ErrorPayload(
    "PROJECT_NOT_FOUND",
    "PROJECT not found"
  )

  private val missingCapabilityExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You can't manage projects"
  )

  val createProjectErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на создание нового проекта.",
        missingCapabilityExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "INSUFFICIENT_PERMISSIONS" || payload.code == "MISSING_CAPABILITY"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Указанный проект не найден.",
        projectNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PROJECT_NOT_FOUND"
        case _ => false
      },

      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val getProjectErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Проект не найден.",
        projectNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PROJECT_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
