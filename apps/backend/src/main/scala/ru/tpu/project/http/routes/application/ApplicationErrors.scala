package ru.tpu.project.http.routes.application

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object ApplicationErrors:

  val applicationErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Недостаточно прав или заявка принадлежит другому проекту.",
        ErrorPayload("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this.")
      )) {
        case (_, p: ErrorPayload) => p.code == "INSUFFICIENT_PERMISSIONS" || p.code == "ACCESS_DENIED"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Заявка или роль не найдена.",
        ErrorPayload("APPLICATION_NOT_FOUND", "Application not found")
      )) {
        case (_, p: ErrorPayload) => p.code == "APPLICATION_NOT_FOUND" || p.code == "ROLE_NOT_FOUND"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Conflict,
        "Активная заявка или приглашение на эту роль уже существует.",
        ErrorPayload("APPLICATION_ALREADY_EXISTS", "Active application for this role already exists")
      )) {
        case (_, p: ErrorPayload) =>
          p.code == "APPLICATION_ALREADY_EXISTS" || p.code == "INVITATION_ALREADY_EXISTS"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации.",
        ErrorPayload("ROLE_FULL", "No free spots available on this role")
      )) {
        case (_, p: ErrorPayload) =>
          p.code == "ROLE_FULL" || p.code == "PROJECT_NOT_ACCEPTING" ||
          p.code == "INVALID_STATUS" || p.code == "INVALID_APPLICATION_STATUS" ||
          p.code == "TOO_MANY_ACTIVE_APPLICATIONS" || p.code == "TOO_MANY_PROJECT_APPLICATIONS"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
