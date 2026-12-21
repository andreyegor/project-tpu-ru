package ru.tpu.project.http.routes.auth

import sttp.model.StatusCode
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.http.openapi.OpenApiCommon.*

object AuthErrors:
  private val authorizationFailedExample = ErrorPayload(
    "AUTHORIZATION_FAILED",
    "Access token cookie is missing or invalid. Authorization failed"
  )

  private val sessionNotFoundExample = ErrorPayload(
    "SESSION_NOT_FOUND",
    "Session not found or expired"
  )

  private val upstreamErrorExample = ErrorPayload(
    "UPSTREAM_ERROR",
    "External auth provider error"
  )

  private val upstreamInvalidJsonExample = ErrorPayload(
    "UPSTREAM_INVALID_JSON",
    "API ТПУ вернул неполные данные пользователя (например, отсутствует email или ФИО). Аккаунт не привязан к профилю ТПУ (такое оказывается бывает)."
  )

  private val upstreamTimeoutExample = ErrorPayload(
    "UPSTREAM_TIMEOUT",
    "External auth provider timeout"
  )

  private val invalidCookieExample = ErrorPayload(
    "INVALID_COOKIE",
    "Refresh token cookie missing or invalid"
  )

  private val invalidReqExample = ErrorPayload(
    "INVALID_REQ",
    "Invalid request"
  )

  val loginErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadRequest,
        "Ошибка валидации запроса. Убедись, что все обязательные поля (code, codeVerifier) ​​заполнены и не пусты.",
        invalidReqExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.BadRequest
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadGateway,
        "API ТПУ вернул неполные данные пользователя (например, отсутствует email или ФИО). Аккаунт не привязан к профилю ТПУ (такое оказывается бывает).",
        upstreamInvalidJsonExample
      )) {
        case (status: StatusCode, payload: ErrorPayload) => status == StatusCode.BadGateway && payload.code == "UPSTREAM_INVALID_JSON"
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadGateway,
        "API ТПУ вернул ошибку или недействительный ответ.",
        upstreamErrorExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.BadGateway
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.GatewayTimeout,
        "Запрос к API ТПУ истек по времени. Вероятно он сейчас лежит)",
        upstreamTimeoutExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.GatewayTimeout
        case _ => false
      },
      oneOfDefaultVariant(
        statusCode.and(jsonBody[ErrorPayload])
      ),
    )

  val refreshErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Рефреш токен отсутствует или невалиден. Нужно залогиниться.",
        invalidCookieExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.Forbidden
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.UnprocessableEntity,
        "Сессия не найдена или истекла. Нужно залогиниться.",
        sessionNotFoundExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.UnprocessableEntity
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.BadGateway,
        "API ТПУ вернул ошибку или недействительный ответ.",
        upstreamErrorExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.BadGateway
        case _ => false
      },
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.GatewayTimeout,
        "Запрос к API ТПУ истек по времени. Вероятно он сейчас лежит)",
        upstreamTimeoutExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.GatewayTimeout
        case _ => false
      },
      oneOfDefaultVariant(
        statusCode.and(jsonBody[ErrorPayload])
      ),
    )
  val logoutErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Forbidden,
        "Отсутствует или недействителен рефреш токен. Запрос на выход отклонен. (что? да!)",
        invalidCookieExample
      )) {
        case (status: StatusCode, _) => status == StatusCode.Forbidden
        case _ => false
      },
      oneOfDefaultVariant(
        statusCode.and(jsonBody[ErrorPayload])
      ),
    )

  val statusErrorOutput: EndpointOutput[(StatusCode, ErrorPayload)] =
    oneOf[(StatusCode, ErrorPayload)](
      oneOfVariantValueMatcher(fixedStatusError(
        StatusCode.Unauthorized,
        "Отсутствует или недействителен access token. Требуется авторизация.",
        authorizationFailedExample
      )) {
        case (_, payload: ErrorPayload) => payload.code == "AUTHORIZATION_FAILED"
        case _ => false
      },
      oneOfDefaultVariant(
        statusCode.and(jsonBody[ErrorPayload])
      ),
    )
