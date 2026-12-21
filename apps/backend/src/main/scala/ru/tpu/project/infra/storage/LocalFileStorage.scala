package ru.tpu.project.infra.storage

import cats.effect.Async

import java.nio.file.Files as JFiles
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

import ru.tpu.project.core.algebra.storage.FileStorage
import ru.tpu.project.core.domain.common.id.NanoId

private class LocalFileStorage[F[_]: Async](uploadDir: String) extends FileStorage[F]:
  def store(bytes: Array[Byte], contentType: String): F[String] =
    Async[F].blocking:
      val ext = contentTypeToExt(contentType)
      val filename = s"${NanoId.random[16].value}.$ext"
      val dir = Paths.get(uploadDir)
      JFiles.createDirectories(dir)
      JFiles.write(dir.resolve(filename), bytes, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
      filename

  def readBytes(filename: String): F[Option[Array[Byte]]] =
    Async[F].blocking:
      val path = Paths.get(uploadDir, filename)
      if JFiles.exists(path) && JFiles.isRegularFile(path) then Some(JFiles.readAllBytes(path))
      else None

  private def contentTypeToExt(ct: String): String = ct match
    case "image/jpeg" => "jpg"
    case "image/png" => "png"
    case "image/gif" => "gif"
    case "image/webp" => "webp"
    case _ => "bin"

object LocalFileStorage:
  def impl[F[_]: Async](uploadDir: String): FileStorage[F] =
    new LocalFileStorage[F](uploadDir)
