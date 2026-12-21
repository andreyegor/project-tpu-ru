package ru.tpu.project.infra.client.infinity

import cats.effect.IO
import io.circe.Json
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.circe.*
import org.http4s.client.Client
import org.http4s.implicits.*
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

class InfinityEmbeddingClientSpec extends CatsEffectSuite:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  private def client(handler: Request[IO] => IO[Response[IO]]) =
    InfinityEmbeddingClient.impl(InfinityConfig(uri"http://infinity.test", "test-model"), Client.fromHttpApp(HttpApp[IO](handler)))

  test("the model receives the original input order and out-of-order results are realigned by index"):
    val input = List("навыки", "цели проекта")
    val api = client: req =>
      assertEquals(req.method, Method.POST)
      assertEquals(req.uri, uri"http://infinity.test/embeddings")
      req.as[Json].map: body =>
        assertEquals(body.hcursor.get[String]("model"), Right("test-model"))
        assertEquals(body.hcursor.get[List[String]]("input"), Right(input))
        Response[IO](Status.Ok).withEntity("""{"data":[{"index":1,"embedding":[0.3,1]},{"index":0,"embedding":[0.1,2]}]}""")
    api.embed(input).value.map: result =>
      assertEquals(result.map(_.map(_.toList)), Right(List(List(0.1, 2d), List(0.3, 1d))))

  test("HTTP failures, malformed JSON and socket timeouts return distinguishable client errors"):
    val unavailable = client(_ => IO.pure(Response[IO](Status.BadGateway)))
    val invalid = client(_ => IO.pure(Response[IO](Status.Ok).withEntity("{")))
    val timeout = client(_ => IO.raiseError(new java.net.SocketTimeoutException("timeout")))
    for
      status <- unavailable.embed(List("a")).value
      malformed <- invalid.embed(List("b")).value
      timedOut <- timeout.embed(List("c")).value
    yield
      assertEquals(status.left.map(_.code), Left("INFINITY_ERROR"))
      assertEquals(malformed.left.map(_.code), Left("INFINITY_INVALID_JSON"))
      assertEquals(timedOut.left.map(_.code), Left("INFINITY_TIMEOUT"))
