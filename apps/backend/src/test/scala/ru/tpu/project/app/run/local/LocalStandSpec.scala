package ru.tpu.project.app.run.local

import cats.effect.IO
import cats.effect.Ref
import com.comcast.ip4s.*
import doobie.Transactor
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.client.Client
import org.http4s.ember.server.EmberServerBuilder
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.nio.file.Files
import java.nio.file.Path

import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.infra.client.infinity.InfinityConfig
import ru.tpu.project.infra.client.meilisearch.MeilisearchConfig
import ru.tpu.project.infra.http.SecurityCookiesProvider

class LocalStandSpec extends CatsEffectSuite:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  test("local sessions set and clear root cookies over plain HTTP"):
    val provider = SecurityCookiesProvider.developmentImpl
    val access = SessionAccessToken("access-value")
    val refresh = SessionRefreshToken("refresh-value")
    val accessCookie = provider.createAccessCookie(access)
    val refreshCookie = provider.createRefreshCookie(refresh)
    val request = Request[IO]()
      .addCookie(accessCookie.name, accessCookie.content)
      .addCookie(refreshCookie.name, refreshCookie.content)
    assertEquals(provider.findAccessCookie(request), Some(access))
    assertEquals(provider.findRefreshCookie(request), Some(refresh))
    List(accessCookie, refreshCookie, provider.deleteAccesCookie, provider.deleteRefreshCookie).foreach: cookie =>
      assertEquals(cookie.path, Some("/"))
      assert(cookie.httpOnly)
      assert(!cookie.secure)
      assertEquals(cookie.sameSite, Some(SameSite.Lax))
    assertEquals(accessCookie.maxAge, Some(3600L))
    assertEquals(refreshCookie.maxAge, Some(31L * 24 * 60 * 60))
    assertEquals(provider.deleteAccesCookie.name, accessCookie.name)
    assertEquals(provider.deleteRefreshCookie.name, refreshCookie.name)
    assertEquals(provider.deleteAccesCookie.maxAge, Some(0L))
    assertEquals(provider.deleteRefreshCookie.maxAge, Some(0L))

  test("local setup uses the supplied client for Meilisearch and a dedicated connection for Infinity"):
    val infinity = HttpApp[IO]: request =>
      assertEquals(request.method, Method.POST)
      assertEquals(request.uri.path.renderString, "/embeddings")
      IO.pure(Response[IO](Status.Ok).withEntity("""{"data":[{"index":0,"embedding":[3.0,4.0]}]}"""))
    EmberServerBuilder.default[IO].withHost(ipv4"127.0.0.1").withPort(port"0").withHttpApp(infinity).build.use: server =>
      val key = java.util.Base64.getEncoder.encodeToString(Array.fill[Byte](32)(1))
      val config = ModulesBuilder.Secrets(
        "test-secret", key, MeilisearchConfig(server.baseUri, "test-key"),
        InfinityConfig(server.baseUri), "/tmp/tpu-wiring-upload", "http://test"
      )
      val repo = Transactor.fromDriverManager[IO]("org.postgresql.Driver", "jdbc:unused", None)
      for
        calls <- Ref.of[IO, List[Method]](Nil)
        http = Client.fromHttpApp(HttpApp[IO](request => calls.update(request.method :: _).as(Response[IO](Status.Ok))))
        response <- ModulesBuilder.make[IO](config, http, repo).use(_.embeddingClient.embed(List("text")).value)
        methods <- calls.get
      yield
        assertEquals(methods, List(Method.PATCH))
        assertEquals(response.map(_.map(_.toList)), Right(List(List(3.0, 4.0))))

  test("local compose warms up the 312-dimensional model before starting the backend"):
    val compose = Files.readString(Path.of("..", "..", "infra", "local", "compose.yml"))
    val service = """(?ms)^  sentence-transformer:\s*\n(.*?)(?=^  [a-zA-Z-]+:|\z)""".r
      .findFirstMatchIn(compose).map(_.group(1)).getOrElse(fail("Missing Infinity service"))
    assert(service.contains("michaelf34/infinity"))
    assert(service.contains("cointegrated/rubert-tiny2"))
    assert(!service.contains("--no-model-warmup"))
    assert(service.contains("healthcheck:"))
    assert(service.contains("/health"))
    assert(service.contains("start_period: 20m"))
    val healthyGate = """(?s)  backend:.*?sentence-transformer:\s*\n\s*condition:\s*service_healthy""".r
    assert(healthyGate.findFirstIn(compose).isDefined)
