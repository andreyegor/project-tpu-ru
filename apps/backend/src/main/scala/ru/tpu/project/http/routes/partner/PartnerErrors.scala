package ru.tpu.project.http.routes.partner

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object PartnerErrors:

  private val partnerNotFoundExample = ErrorPayload(
    "PARTNER_NOT_FOUND",
    "Partner not found"
  )

  private val invalidReqExample = ErrorPayload(
    "КОД_ПЕНИС",
    "Inappropriate phrase found"
  )

  private val missingCapabilityExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "Only admin can manage partners"
  )

  val createPartnerErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации партнёра или неверный формат тела запроса.",
        invalidReqExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "КОД_ПЕНИС" || payload.code == "INVALID_REQ"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на создание нового партнёра. Нужна роль Admin.",
        missingCapabilityExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "INSUFFICIENT_PERMISSIONS" || payload.code == "MISSING_CAPABILITY"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Указанный партнёр не найден.",
        partnerNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PARTNER_NOT_FOUND"
        case _ => false
      },

      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val getPartnerErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Партнёр не найден.",
        partnerNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "PARTNER_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
