package ru.tpu.project.app.run

import cats.effect.IO
import cats.effect.Ref
import com.comcast.ip4s.*
import doobie.Transactor
import fs2.io.file.Files
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.client.Client
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.implicits.*
import org.typelevel.ci.CIStringSyntax
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import ru.tpu.project.app.domain.Modules
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.infra.client.infinity.InfinityConfig
import ru.tpu.project.infra.client.meilisearch.MeilisearchConfig
import ru.tpu.project.infra.client.tpu.TPUAPIConfig
import ru.tpu.project.infra.crypto.AesGcmTokenEncryptor

class HttpProfilesSpec extends CatsEffectSuite:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  private def checkCookies(modules: Modules[IO], accessPath: String, refreshPath: String): Unit =
    val provider = modules.securityCookiesProvider
    val access = SessionAccessToken("test-access")
    val refresh = SessionRefreshToken("test-refresh")
    val a = provider.createAccessCookie(access)
    val r = provider.createRefreshCookie(refresh)
    val req = Request[IO]().addCookie(a.name, a.content).addCookie(r.name, r.content)
    assertEquals(provider.findAccessCookie(req), Some(access))
    assertEquals(provider.findRefreshCookie(req), Some(refresh))
    assertEquals(provider.findAccessCookie(Request[IO]()), None)
    assertEquals(provider.findRefreshCookie(Request[IO]()), None)
    List((a, provider.deleteAccesCookie, accessPath), (r, provider.deleteRefreshCookie, refreshPath)).foreach: (cookie, expired, path) =>
      assertEquals(cookie.name, expired.name)
      assertEquals(cookie.path, Some(path))
      assertEquals(expired.path, cookie.path)
      assertEquals(expired.maxAge, Some(0L))
      assertEquals(expired.content, "")
      assert(cookie.secure && cookie.httpOnly && expired.secure && expired.httpOnly)
      assertEquals(cookie.sameSite, Some(SameSite.None))

  private def checkRoutes(app: HttpApp[IO], allowed: String, denied: String): IO[Unit] =
    def preflight(origin: String) =
      app.run(Request[IO](Method.OPTIONS, uri"/api/auth/status").putHeaders(
        Header.Raw(ci"Origin", origin), Header.Raw(ci"Access-Control-Request-Method", "GET")
      )).map(_.headers.get(ci"Access-Control-Allow-Origin").map(_.head.value))
    for
      _ <- assertIO(preflight(allowed), Some(allowed))
      _ <- assertIO(preflight(denied), None)
      _ <- assertIO(app.run(Request[IO](uri = uri"/auth/status")).map(_.status), Status.NotFound)
      _ <- assertIO(app.run(Request[IO](uri = uri"/api/auth/status")).map(_.status), Status.Unauthorized)
    yield ()

  test("local, dev and prod wire the protected API with environment-specific cookie scope and origins"):
    val xa = Transactor.fromDriverManager[IO]("org.postgresql.Driver", "jdbc:unused", None)
    val key = AesGcmTokenEncryptor.generate()
    val loopback = "http://localhost:5173"
    val publicOrigin = "https://project.tpu.ru"
    val university = TPUAPIConfig(uri"http://api.test", uri"http://oauth.test", uri"http://app.test", "key", "client", "secret")
    for
      calls <- Ref.of[IO, List[(Method, String)]](Nil)
      external = HttpApp[IO](r => calls.update((r.method, r.uri.path.renderString) :: _).as(Response[IO](Status.Accepted)))
      _ <- EmberServerBuilder.default[IO].withHost(ipv4"127.0.0.1").withPort(port"0").withHttpApp(external).build.use: server =>
        val meili = MeilisearchConfig(server.baseUri, "test-key")
        val infinity = InfinityConfig(server.baseUri)
        val client = Client.fromHttpApp(external)
        Files[IO].tempDirectory.use: dir =>
          val localConfig = local.ModulesBuilder.Secrets("test-secret", key, meili, infinity, dir.toString, loopback)
          val devConfig = dev.ModulesBuilder.Secrets("test-secret", key, university, meili, infinity, dir.toString, loopback)
          val prodConfig = prod.ModulesBuilder.Secrets("test-secret", key, university, meili, infinity, dir.toString, publicOrigin)
          for
            _ <- local.ModulesBuilder.make(localConfig, client, xa).use: modules =>
              local.HttpAppBuilder.build(modules).flatMap(checkRoutes(_, loopback, publicOrigin))
            _ <- dev.ModulesBuilder.make(devConfig, client, xa).use: modules =>
              checkCookies(modules, "/dev/api", "/dev/api/auth")
              dev.HttpAppBuilder.build(modules).flatMap(checkRoutes(_, loopback, "http://localhost:9999"))
            _ <- prod.ModulesBuilder.make(prodConfig, client, xa).use: modules =>
              checkCookies(modules, "/api/", "/api/auth/")
              prod.HttpAppBuilder.build(modules).flatMap(checkRoutes(_, publicOrigin, loopback))
          yield ()
      observed <- calls.get
    yield assertEquals(observed, List.fill(3)((Method.PATCH, "/indexes/projects/settings")))
