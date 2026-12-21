package ru.tpu.project.http.routes.upload

import cats.effect.Async
import cats.syntax.all.*
import org.http4s.*
import org.http4s.dsl.Http4sDsl
import org.http4s.headers.`Content-Type`

import ru.tpu.project.core.algebra.storage.FileStorage

object FileRoutes:
  private val safeFilename = "^[A-Za-z0-9_\\-]{16}\\.(jpg|png|gif|webp)$".r

  def routes[F[_]: Async](fileStorage: FileStorage[F]): HttpRoutes[F] =
    val dsl = new Http4sDsl[F] {}
    import dsl.*

    HttpRoutes.of[F]:
      case GET -> Root / "files" / filename =>
        if safeFilename.matches(filename) then
          fileStorage.readBytes(filename).flatMap:
            case Some(bytes) =>
              val ct = `Content-Type`(detectMediaType(filename))
              Ok(fs2.Stream.chunk(fs2.Chunk.array(bytes)).covary[F]).map(_.withContentType(ct))
            case None => NotFound()
        else
          NotFound()

  private def detectMediaType(filename: String): MediaType =
    filename.split("\\.").lastOption match
      case Some("jpg") => MediaType.image.jpeg
      case Some("png") => MediaType.image.png
      case Some("gif") => MediaType.image.gif
      case Some("webp") => new MediaType("image", "webp")
      case _ => MediaType.application.`octet-stream`
