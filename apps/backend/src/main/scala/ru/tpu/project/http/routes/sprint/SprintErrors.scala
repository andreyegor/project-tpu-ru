package ru.tpu.project.http.routes.sprint

import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object SprintErrors:

  private val sprintNotFoundExample = ErrorPayload(
    "SPRINT_NOT_FOUND",
    "Sprint not found"
  )

  private val projectNotFoundExample = ErrorPayload(
    "PROJECT_NOT_FOUND",
    "Project not found"
  )

  private val invalidMonthExample = ErrorPayload(
    "INVALID_MONTH",
    "Month must be between 1 and 12"
  )

  private val invalidYearExample = ErrorPayload(
    "INVALID_YEAR",
    "Year must be a positive integer"
  )

  val getSprintErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Sprint not found.",
        sprintNotFoundExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "SPRINT_NOT_FOUND"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Project not found.",
        projectNotFoundExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "PROJECT_NOT_FOUND"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Invalid month parameter.",
        invalidMonthExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "INVALID_MONTH"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Invalid year parameter.",
        invalidYearExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "INVALID_YEAR"
        case _ => false
      },

      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
