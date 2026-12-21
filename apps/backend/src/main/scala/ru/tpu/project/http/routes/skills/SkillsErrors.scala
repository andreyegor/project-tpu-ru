package ru.tpu.project.http.routes.skills

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object SkillsErrors:

  private val skillNotFoundExample = ErrorPayload(
    "SKILL_NOT_FOUND",
    "Skill not found"
  )

  private val invalidInputExample = ErrorPayload(
    "INVALID_INPUT",
    "Invalid input parameters"
  )

  val findSkillsErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации параметров поиска.",
        invalidInputExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INVALID_INPUT"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val getSkillErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Скилл не найден.",
        skillNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "SKILL_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val createSkillErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации данных скилла.",
        invalidInputExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INVALID_INPUT"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val updateSkillErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.NotFound,
        "Скилл для обновления не найден.",
        skillNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "SKILL_NOT_FOUND"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации данных скилла.",
        invalidInputExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "INVALID_INPUT"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val deleteSkillErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Скилл для удаления не найден.",
        skillNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "SKILL_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
