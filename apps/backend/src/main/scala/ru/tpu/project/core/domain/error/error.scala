package ru.tpu.project.core.domain.error
import cats.effect.Concurrent
import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import org.http4s.Challenge
import org.http4s.EntityEncoder
import org.http4s.Response
import org.http4s.circe.jsonEncoderOf
import org.http4s.dsl.Http4sDsl
import org.http4s.headers.`WWW-Authenticate`
import sttp.model.StatusCode
import sttp.tapir.Schema

sealed trait AppError extends Throwable with Product with Serializable:
  val code: String
  val msg: String

  final override def getMessage: String = AppError.encode(code, msg)

  final override def toString: String = getMessage

  def toResponse[F[_]: Concurrent]: F[Response[F]] =
    val dsl = new Http4sDsl[F] {}
    import dsl.*
    import org.http4s.circe.CirceEntityEncoder.*
    val payload = ErrorPayload(this.code, this.msg)

    this match
      case _: RepositoryError.NotFound => UnprocessableEntity(payload)
      case _: RepositoryError.Conflict => Conflict(payload)
      case _: UserError.Conflict => Conflict(payload)
      case _: ValidationError => BadRequest(payload)
      case _: SecurityError.NotValid => Forbidden(payload)
      case _: AccessError.Forbidden => Forbidden(payload)
      case _: AccessError.AuthorizationFailed => Unauthorized(`WWW-Authenticate`(Challenge("Cookie", "project-tpu-ru")), payload)
      case _: ClientError.Timeout => GatewayTimeout(payload)
      case _: ClientError => BadGateway(payload)

  def toTapir: (StatusCode, ErrorPayload) =
    val payload = ErrorPayload(this.code, this.msg)

    this match
      case _: RepositoryError.NotFound => (StatusCode.UnprocessableEntity, payload)
      case _: RepositoryError.Conflict => (StatusCode.Conflict, payload)
      case _: UserError.Conflict => (StatusCode.Conflict, payload)
      case _: ValidationError => (StatusCode.BadRequest, payload)
      case _: SecurityError.NotValid => (StatusCode.Forbidden, payload)
      case _: AccessError.Forbidden => (StatusCode.Forbidden, payload)
      case _: AccessError.AuthorizationFailed => (StatusCode.Unauthorized, payload)
      case _: ClientError.Timeout => (StatusCode.GatewayTimeout, payload)
      case _: ClientError => (StatusCode.BadGateway, payload)

case class ErrorPayload(code: String, msg: String)

object AppError:
  private val markerPrefix = "APP_ERROR|"

  def encode(code: String, msg: String): String =
    s"$markerPrefix$code|$msg"

  def decode(message: String): Option[(String, String)] =
    if !message.startsWith(markerPrefix) then None
    else
      val raw = message.stripPrefix(markerPrefix)
      val delimiterIndex = raw.indexOf('|')
      if delimiterIndex <= 0 then None
      else Some((raw.substring(0, delimiterIndex), raw.substring(delimiterIndex + 1)))

object ErrorPayload:
  given Encoder[ErrorPayload] = deriveEncoder
  given Decoder[ErrorPayload] = deriveDecoder

  given Schema[ErrorPayload] = Schema.derived[ErrorPayload]

  given [F[_]]: EntityEncoder[F, ErrorPayload] = jsonEncoderOf[F, ErrorPayload]

sealed trait RepositoryError extends AppError
object RepositoryError:
  final case class NotFound(
    override val code: String,
    override val msg: String
  ) extends RepositoryError
  final case class Conflict(
    override val code: String,
    override val msg: String
  ) extends RepositoryError

sealed trait UserError extends AppError
object UserError:
  final case class Conflict(
    override val code: String,
    override val msg: String
  ) extends UserError

sealed trait ClientError extends AppError
object ClientError:
  final case class AuthFailed(
    override val code: String,
    override val msg: String
  ) extends ClientError
  final case class BadRequest(
    override val code: String,
    override val msg: String
  ) extends ClientError
  final case class UnexpectedStatus(
    override val code: String,
    override val msg: String
  ) extends ClientError
  final case class InvalidJson(
    override val code: String,
    override val msg: String
  ) extends ClientError
  final case class Timeout(
    override val code: String,
    override val msg: String
  ) extends ClientError

sealed trait ValidationError extends AppError
object ValidationError:
  final case class TooLong(
    override val code: String,
    override val msg: String
  ) extends ValidationError
  final case class Invalid(
    override val code: String,
    override val msg: String
  ) extends ValidationError

sealed trait SecurityError extends AppError
object SecurityError:
  final case class NotValid(
    override val code: String,
    override val msg: String
  ) extends SecurityError

sealed trait AccessError extends AppError
object AccessError:
  final case class Forbidden(
    override val code: String,
    override val msg: String
  ) extends AccessError
  final case class AuthorizationFailed(
    override val code: String,
    override val msg: String
  ) extends AccessError
