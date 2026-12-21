package ru.tpu.project.http.common

import cats.effect.IO
import io.circe.parser.decode
import munit.CatsEffectSuite
import org.http4s.MediaType
import org.http4s.Method
import org.http4s.Request
import org.http4s.Status
import org.http4s.Uri
import org.http4s.headers.`Content-Type`
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.sprint.WorkHours
import ru.tpu.project.core.domain.project.sprint.dto.SubmitSprintHoursPayload

class TapirCommonSpec extends CatsEffectSuite:
  private val hours = endpoint.get.in("hours").in(query[WorkHours]("hours")).out(plainBody[Int])
    .serverLogicSuccess[IO](h => IO.pure(h.value))

  private val nested = endpoint.get.in("nested").in(query[String]("value").mapDecode[String](value =>
    DecodeResult.Error(value, new IllegalArgumentException("wrapper", ValidationError.Invalid("BAD_FIELD", "Invalid value")))
  )(identity))
    .serverLogicSuccess[IO](_ => IO.unit)

  private val submit = endpoint.post.in("hours").in(jsonBody[SubmitSprintHoursPayload])
    .serverLogicSuccess[IO](_ => IO.unit)

  private val app = TapirCommon.serverInterpreter[IO].toRoutes(List(hours, nested, submit)).orNotFound

  private def checkBadRequest(request: Request[IO], code: String)(using munit.Location): IO[ErrorPayload] =
    app.run(request).flatMap: response =>
      assertEquals(response.status, Status.BadRequest)
      assertEquals(response.contentType.map(_.mediaType), Some(MediaType.application.json))
      response.as[String].map: body =>
        val payload = decode[ErrorPayload](body).fold(e => fail(e.getMessage), identity)
        assertEquals(payload.code, code)
        assert(payload.msg.nonEmpty)
        payload

  private def get(path: String) = Request[IO](uri = Uri.unsafeFromString(path))
  private def post(body: String) = Request[IO](Method.POST, Uri.unsafeFromString("/hours"))
    .withEntity(body).putHeaders(`Content-Type`(MediaType.application.json))

  test("domain query failures preserve the code and message even through a wrapper"):
    for
      valid <- app.run(get("/hours?hours=40"))
      _ <- assertIO(valid.as[String], "40")
      direct <- checkBadRequest(get("/hours?hours=41"), "INVALID_HOURS")
      _ = assertEquals(direct.msg, "Hours must be between 0 and 40")
      wrapped <- checkBadRequest(get("/nested?value=invalid"), "BAD_FIELD")
      _ = assertEquals(wrapped.msg, "Invalid value")
    yield ()

  test("missing, repeated and non-numeric query values use the common invalid request code"):
    for
      _ <- checkBadRequest(get("/hours"), "INVALID_REQUEST")
      _ <- checkBadRequest(get("/hours?hours=1&hours=2"), "INVALID_REQUEST")
      _ <- checkBadRequest(get("/hours?hours=not-a-number"), "INVALID_REQUEST")
    yield ()

  test("JSON decoding distinguishes a bad root from a bad entry in an hours batch"):
    for
      root <- checkBadRequest(post("null"), "INVALID_REQUEST")
      _ = assert(!root.msg.contains("field ''"))
      nested <- checkBadRequest(post("""{"records":[{"studentId":1,"weekNumber":1,"hours":"bad"}]}"""), "INVALID_REQUEST")
      _ = assert(nested.msg.contains("records") && nested.msg.contains("hours"), nested.msg)
    yield ()
