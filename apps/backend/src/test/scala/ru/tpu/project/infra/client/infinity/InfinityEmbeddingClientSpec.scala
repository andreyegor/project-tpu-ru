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

  private def response(body: String) =
    client(_ => IO.pure(Response[IO](Status.Ok).withEntity(body))).embed(List("теги", "описание")).value

  List(
    "empty" -> List.empty[Int],
    "missing" -> List(0),
    "extra" -> List(0, 1, 2),
    "duplicate" -> List(1, 1),
    "negative" -> List(-1, 0),
    "gap" -> List(0, 2)
  ).foreach: (kind, indices) =>
    test(s"the client rejects $kind result indices before associating vectors with texts"):
      val items = indices.map(i => s"""{"index":$i,"embedding":[0.4,0.8]}""").mkString(",")
      response(s"""{"data":[$items]}""").map: result =>
        val expected = if indices.size == 2 then "INFINITY_INVALID_JSON" else "VECTOR_COUNT_MISMATCH"
        assertEquals(result.left.map(_.code), Left(expected))

  test("a valid JSON document with missing fields is reported as an invalid Infinity response"):
    response("""{"data":[{"index":0}]}""").map: result =>
      assertEquals(result.left.map(_.code), Left("INFINITY_INVALID_JSON"))

  test("paired embeddings must have a nonzero common dimension before averaging"):
    import cats.syntax.all.*
    List(("[]", "[]"), ("[1,2]", "[3]")).traverse_ : (tags, text) =>
      response(s"""{"data":[{"index":0,"embedding":$tags},{"index":1,"embedding":$text}]}""").map: result =>
        assertEquals(result.left.map(_.code), Left("INFINITY_INVALID_JSON"))

  test("an unexpected client failure propagates unchanged instead of being reported as a parse error or a timeout"):
    val failure = new IllegalStateException("Response stream closed")
    val broken = client(_ => IO.raiseError(failure))
    broken.embed(List("описание")).value.attempt.map: result =>
      assert(result.left.exists(_ eq failure))
