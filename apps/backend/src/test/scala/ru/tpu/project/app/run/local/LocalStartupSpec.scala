package ru.tpu.project.app.run.local

import cats.effect.ExitCode
import cats.effect.IO
import cats.effect.unsafe.implicits.global
import munit.FunSuite
import org.http4s.implicits.*
import scala.jdk.CollectionConverters.*

import java.net.URLClassLoader
import java.nio.file.Path

import ru.tpu.project.app.run.dev
import ru.tpu.project.app.run.prod
import ru.tpu.project.infra.client.infinity.InfinityConfig
import ru.tpu.project.infra.client.meilisearch.MeilisearchConfig
import ru.tpu.project.infra.client.tpu.TPUAPIConfig

// A fresh JVM lets us check the real sys.env readers without touching the parent environment.
object LocalStartupProbe:
  def main(args: Array[String]): Unit =
    val jdbc = "jdbc:postgresql://localhost/test"
    val search = MeilisearchConfig(uri"http://search.test", "test-search-key")
    val infinity = InfinityConfig(uri"http://infinity.test")
    val university = TPUAPIConfig(
      uri"https://university.test", uri"https://oauth.test", uri"https://frontend.test/callback",
      "test-api", "test-client", "test-oauth"
    )
    val devSettings = dev.ShowcasebackendServer.loadSecrets[IO]
    val prodSettings = prod.ShowcasebackendServer.loadSecrets[IO]
    args.head match
      case "local" =>
        val (database, modules) = ShowcasebackendServer.loadSecrets[IO].unsafeRunSync()
        assert(database.jdbc == jdbc)
        assert(modules.tokensBuilderKey == "test-signing-key")
        assert(modules.publicBaseUrl == "http://frontend.test")
        assert(modules.meilisearchConfig == search && modules.infinityConfig == infinity)
        for settings <- List(devSettings.void, prodSettings.void) do
          val result = settings.attempt.unsafeRunSync()
          assert(result.left.exists(_.getMessage.contains("TPU_API_DOMAIN")))
      case "configured" =>
        val (devDb, devModules) = devSettings.unsafeRunSync()
        val (prodDb, prodModules) = prodSettings.unsafeRunSync()
        assert(devDb.jdbc == jdbc && prodDb.jdbc == jdbc)
        assert(devModules.apiConfig == university && prodModules.apiConfig == university)
        assert(devModules.meilisearchConfig == search && prodModules.meilisearchConfig == search)
        assert(devModules.infinityConfig == infinity && prodModules.infinityConfig == infinity)
        assert(devModules.publicBaseUrl == "http://frontend.test" && prodModules.publicBaseUrl == devModules.publicBaseUrl)
        assert(devModules.uploadDir == "/tmp/tpu-config-upload" && prodModules.uploadDir == devModules.uploadDir)
      case "missing" =>
        for entry <- List(Main, dev.Main, prod.Main) do
          assert(entry.run(List("unexpected")).unsafeRunSync() == ExitCode.Error)
          val result = entry.run(Nil).attempt.unsafeRunSync()
          assert(result.left.exists(_.getMessage.contains("TOKENS_ENCRYPTION_KEY")))

class LocalStartupSpec extends FunSuite:
  private val base = Map(
    "JDBC_DATABASE_URL" -> "jdbc:postgresql://localhost/test",
    "TOKENS_SECRET_KEY" -> "test-signing-key",
    "TOKENS_ENCRYPTION_KEY" -> "test-encryption-key",
    "MEILISEARCH_HOST" -> "http://search.test",
    "MEILISEARCH_API_KEY" -> "test-search-key",
    "INFINITY_HOST" -> "http://infinity.test",
    "UPLOAD_DIR" -> "/tmp/tpu-config-upload",
    "PUBLIC_BASE_URL" -> "http://frontend.test"
  )
  private val tpu = Map(
    "TPU_API_DOMAIN" -> "https://university.test",
    "TPU_OAUTH_DOMAIN" -> "https://oauth.test",
    "TPU_OAUTH_REDIRECT_URI" -> "https://frontend.test/callback",
    "TPU_API_KEY" -> "test-api",
    "TPU_OAUTH_CLIENT_ID" -> "test-client",
    "TPU_OAUTH_CLIENT_SECRET" -> "test-oauth"
  )

  test("only local configuration loads without university credentials or endpoints"):
    probe("local", base)

  test("dev and prod bind search, uploads and all university settings independently"):
    probe("configured", base ++ tpu)

  test("all entry points reject unexpected arguments and fail before connecting when token settings are missing"):
    probe("missing", (base ++ tpu).updated("JDBC_DATABASE_URL", "jdbc:unused") - "TOKENS_ENCRYPTION_KEY")

  private def probe(mode: String, variables: Map[String, String])(using munit.Location): Unit =
    val urls = Iterator.iterate(getClass.getClassLoader)(_.getParent).takeWhile(_ != null).collect:
      case loader: URLClassLoader => loader.getURLs.toList
    val files = urls.flatten.map(url => Path.of(url.toURI).toString).toList.distinct
    val classpath = if files.isEmpty then System.getProperty("java.class.path") else files.mkString(java.io.File.pathSeparator)
    val executable = Path.of(System.getProperty("java.home"), "bin", "java").toString
    val builder = new ProcessBuilder(executable, "-cp", classpath, "ru.tpu.project.app.run.local.LocalStartupProbe", mode)
    builder.environment().clear()
    builder.environment().putAll(variables.asJava)
    val process = builder.redirectErrorStream(true).start()
    try
      assert(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "Configuration probe timed out")
      val output = new String(process.getInputStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
      assertEquals(process.exitValue(), 0, clues(output))
    finally
      if process.isAlive then
        val _ = process.destroyForcibly()
