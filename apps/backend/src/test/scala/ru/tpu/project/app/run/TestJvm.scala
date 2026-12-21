package ru.tpu.project.app.run

import scala.jdk.CollectionConverters.*

import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Isolate process-wide settings such as the working directory and environment variables. */
private[run] object TestJvm extends munit.Assertions:
  def run(
    main: String,
    args: List[String] = Nil,
    environment: Map[String, String] = Map.empty,
    directory: Path = Path.of(".")
  )(using munit.Location
  ): Unit =
    val urls = Iterator.iterate(getClass.getClassLoader)(_.getParent).takeWhile(_ != null).collect:
      case loader: URLClassLoader => loader.getURLs.toList
    val paths = urls.flatten.map(url => Path.of(url.toURI).toAbsolutePath.toString).toList.distinct
    val classpath = if paths.isEmpty then System.getProperty("java.class.path") else paths.mkString(java.io.File.pathSeparator)
    val executable = Path.of(System.getProperty("java.home"), "bin", "java").toString
    val builder = new ProcessBuilder((List(executable, "-cp", classpath, main) ++ args).asJava)
    builder.environment().clear()
    builder.environment().putAll(environment.asJava)
    val log = Files.createTempFile("tpu-test-jvm-", ".log")
    try
      val process = builder.directory(directory.toFile).redirectErrorStream(true).redirectOutput(log.toFile).start()
      try
        assert(process.waitFor(45, TimeUnit.SECONDS), s"$main timed out")
        assertEquals(process.exitValue(), 0, clues(Files.readString(log)))
      finally
        if process.isAlive then
          val _ = process.destroyForcibly().waitFor()
    finally Files.delete(log)
