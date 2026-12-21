package ru.tpu.project.app.run.local

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import munit.FunSuite
import scala.jdk.CollectionConverters.*

import java.net.URLClassLoader
import java.nio.file.Path

object LocalStartupProbe:
  def main(@scala.annotation.unused args: Array[String]): Unit =
    val (database, modules) = ShowcasebackendServer.loadSecrets[IO].unsafeRunSync()
    assert(database.jdbc == "jdbc:postgresql://localhost/test")
    assert(modules.tokensBuilderKey == "test-signing-key")
    assert(modules.publicBaseUrl == "http://frontend.test")

class LocalStartupSpec extends FunSuite:
  test("local configuration loads without university credentials or endpoints"):
    val variables = Map(
      "JDBC_DATABASE_URL" -> "jdbc:postgresql://localhost/test",
      "TOKENS_SECRET_KEY" -> "test-signing-key",
      "TOKENS_ENCRYPTION_KEY" -> "test-encryption-key",
      "MEILISEARCH_HOST" -> "http://search.test",
      "MEILISEARCH_API_KEY" -> "test-search-key",
      "INFINITY_HOST" -> "http://infinity.test",
      "UPLOAD_DIR" -> "/tmp/tpu-config-upload",
      "PUBLIC_BASE_URL" -> "http://frontend.test"
    )
    val urls = Iterator.iterate(getClass.getClassLoader)(_.getParent).takeWhile(_ != null).collect:
      case loader: URLClassLoader => loader.getURLs.toList
    val files = urls.flatten.map(url => Path.of(url.toURI).toString).toList.distinct
    val classpath = if files.isEmpty then System.getProperty("java.class.path") else files.mkString(java.io.File.pathSeparator)
    val executable = Path.of(System.getProperty("java.home"), "bin", "java").toString
    val builder = new ProcessBuilder(executable, "-cp", classpath, "ru.tpu.project.app.run.local.LocalStartupProbe")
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
