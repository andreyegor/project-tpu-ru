package ru.tpu.project.http.routes.settings

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object SettingsErrors:

  private val settingNotFoundExample = ErrorPayload(
    "SETTING_NOT_FOUND",
    "Setting not found"
  )

  private val missingCapabilityExample = ErrorPayload(
    "INSUFFICIENT_PERMISSIONS",
    "You can't change this setting"
  )

  val getSettingErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Жалоба не найдена.",
        settingNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "SETTING_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )

  val setSettingErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав на изменение этого параметра",
        missingCapabilityExample
      )) {
        case (_, payload: ErrorPayload) =>
          payload.code == "INSUFFICIENT_PERMISSIONS" || payload.code == "MISSING_CAPABILITY"
        case _ => false
      },

      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Указанный параметр не найден.",
        settingNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "SETTING_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
