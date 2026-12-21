package ru.tpu.project.core.http

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.circe.*
import org.http4s.headers.`WWW-Authenticate`

import ru.tpu.project.core.domain.error.*
import ru.tpu.project.core.http.AppHttpHandler.*
import ru.tpu.project.http.openapi.OpenApiCommon

class AppHttpHandlerSpec extends CatsEffectSuite:
  private val code = "EXAMPLE"
  private val msg = "Ошибка | данные не найдены"

  List[(AppError, Status)](
    RepositoryError.NotFound(code, msg) -> Status.UnprocessableContent,
    RepositoryError.Conflict(code, msg) -> Status.Conflict,
    UserError.Conflict(code, msg) -> Status.Conflict,
    ValidationError.Invalid(code, msg) -> Status.BadRequest,
    SecurityError.NotValid(code, msg) -> Status.Forbidden,
    AccessError.Forbidden(code, msg) -> Status.Forbidden,
    AccessError.AuthorizationFailed(code, msg) -> Status.Unauthorized,
    ClientError.Timeout(code, msg) -> Status.GatewayTimeout,
    ClientError.BadRequest(code, msg) -> Status.BadGateway
  ).foreach: (error, expected) =>
    test(s"${error.getClass.getName} preserves its error code and message across HTTP encoders"):
      val payload = ErrorPayload(code, msg)
      assertEquals(AppError.decode(error.getMessage), Some(code -> msg))
      assertEquals(error.toTapir._1.code, expected.code)
      assertEquals(error.toTapir._2, payload)
      val (status, body) = OpenApiCommon.appErrorToTapir(error)
      val middlewareStatus = if expected == Status.Unauthorized then Status.Forbidden else expected
      assertEquals(status.code, middlewareStatus.code)
      assertEquals(body, payload)
      for
        response <- handleAppError[IO](EitherT.leftT(error))
        decoded <- response.as[io.circe.Json]
      yield
        assertEquals(response.status, expected)
        assertEquals(decoded.as[ErrorPayload], Right(payload))
        assertEquals(response.headers.get[`WWW-Authenticate`].isDefined, expected == Status.Unauthorized)

  test("plain exceptions and broken markers are not interpreted as application errors"):
    List("bad input", "APP_ERROR|", "APP_ERROR||msg", "APP_ERROR|code").foreach: message =>
      assertEquals(AppError.decode(message), None)

  test("empty, malformed and valid JSON requests take distinct paths"):
    def decode(text: String) =
      Request[IO]().withEntity(text).decodeAndHandle[String](value =>
        EitherT.rightT(IO.pure(Response[IO](Status.Ok).withEntity(value)))
      )(EitherT.rightT(IO.pure(Response[IO](Status.NoContent))))
    for
      _ <- assertIO(decode("").map(_.status), Status.NoContent)
      _ <- assertIO(decode("{").map(_.status), Status.BadRequest)
      _ <- assertIO(decode("\"Привет\"").flatMap(_.as[String]), "Привет")
    yield ()

  test("validated JSON distinguishes a typed payload from invalid syntax and a wrong field type"):
    import ru.tpu.project.core.http.DecodeValidate.*
    import ru.tpu.project.core.service.project.UpdateProjectStatusRequest
    def parse(body: String) = Request[IO]().withEntity(body).decodeAsValidated[UpdateProjectStatusRequest].value
    for
      valid <- parse("""{"comment":"Причина"}""")
      malformed <- parse("{")
      wrong <- parse("""{"comment":42}""")
    yield
      assertEquals(valid, Right(UpdateProjectStatusRequest(Some("Причина"))))
      List(malformed, wrong).foreach: error =>
        assertEquals(error.left.map(_.code), Left("VALIDATION_ERROR"))
        assert(error.left.exists(_.msg.nonEmpty))
