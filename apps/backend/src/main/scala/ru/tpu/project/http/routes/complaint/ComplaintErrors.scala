package ru.tpu.project.http.routes.complaint

import sttp.model.StatusCode
import sttp.tapir.EndpointOutput
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.oneOf
import sttp.tapir.oneOfDefaultVariant
import sttp.tapir.oneOfVariantValueMatcher
import sttp.tapir.statusCode

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.fixedStatusError

object ComplaintErrors:

  private val complaintNotFoundExample = ErrorPayload(
    "COMPLAINT_NOT_FOUND",
    "Complaint not found"
  )

  val getComplaintErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Жалоба не найдена.",
        complaintNotFoundExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "COMPLAINT_NOT_FOUND"
        case _ => false
      },
      oneOfDefaultVariant(statusCode.and(jsonBody[ErrorPayload]))
    )
