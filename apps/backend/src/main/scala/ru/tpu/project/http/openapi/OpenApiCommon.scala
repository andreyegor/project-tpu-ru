package ru.tpu.project.http.openapi

import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.domain.error
import ru.tpu.project.core.domain.error.ErrorPayload

object OpenApiCommon:
  def fixedStatusError(
    status: StatusCode,
    description: String,
    example: ErrorPayload
  ): EndpointOutput[(StatusCode, ErrorPayload)] =
    statusCode(status)
      .and(
        jsonBody[ErrorPayload]
          .description(description)
          .example(example)
      )
      .map[(StatusCode, ErrorPayload)](payload => (status, payload))(_._2)

  def appErrorToTapir(err: error.AppError): (StatusCode, ErrorPayload) =
    val payload = ErrorPayload(err.code, err.msg)

    err match
      case _: error.RepositoryError.NotFound => (StatusCode.UnprocessableEntity, payload)
      case _: error.RepositoryError.Conflict => (StatusCode.Conflict, payload)
      case _: error.UserError.Conflict => (StatusCode.Conflict, payload)
      case _: error.ValidationError => (StatusCode.BadRequest, payload)
      case _: error.SecurityError.NotValid => (StatusCode.Forbidden, payload)
      case _: error.AccessError.Forbidden => (StatusCode.Forbidden, payload)
      case _: error.AccessError.AuthorizationFailed => (StatusCode.Forbidden, payload)
      case _: error.ClientError.Timeout => (StatusCode.GatewayTimeout, payload)
      case _: error.ClientError => (StatusCode.BadGateway, payload)
