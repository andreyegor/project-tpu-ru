package ru.tpu.project.http.routes.upload

import cats.effect.IO
import cats.syntax.all.*
import fs2.io.file.Files
import io.circe.Json
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.circe.*
import org.http4s.headers.`Content-Type`
import org.http4s.implicits.*
import org.http4s.multipart.Multiparts
import org.http4s.multipart.Part

import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.infra.crypto.TokensBuilder
import ru.tpu.project.infra.storage.LocalFileStorage

class UploadRoutesSpec extends CatsEffectSuite:
  private val tokens = TokensBuilder.impl[IO]("upload-tests")
  private val bytes = Vector[Byte](1, 0, 0, 3, 5, 6, 7)

  private def withFiles(check: HttpApp[IO] => IO[Unit]) =
    Files[IO].tempDirectory.use: dir =>
      val store = LocalFileStorage.impl[IO](dir.toString)
      val routes = UploadRoutes.routes(store, "https://example.org", tokens) <+> FileRoutes.routes(store)
      check(routes.orNotFound)

  private def upload(app: HttpApp[IO], name: String, mediaType: MediaType): IO[Response[IO]] =
    val file = Part.fileData[IO](name, "photo.png", fs2.Stream.emits(bytes), `Content-Type`(mediaType))
    for
      multipart <- Multiparts.forSync[IO].flatMap(_.multipart(Vector(file)))
      access <- tokens.buildAccessToken(UserId(1))
      req = Request[IO](Method.POST, uri"/files/upload").withEntity(multipart).withHeaders(multipart.headers)
      response <- app.run(req.addCookie("accessToken", access.value))
    yield response

  List(
    MediaType.image.jpeg -> "jpg",
    MediaType.image.png -> "png",
    MediaType.image.gif -> "gif",
    new MediaType("image", "webp") -> "webp"
  ).foreach: (media, ext) =>
    test(s"uploaded $ext files get unique URLs and are served with the original content type and bytes"):
      withFiles: app =>
        for
          response <- upload(app, "image", media)
          _ = assertEquals(response.status, Status.Ok)
          json <- response.as[Json]
          url = json.as[UploadResponse].fold(throw _, identity).url
          _ = assert(url.matches(s"https://example[.]org/api/files/[A-Za-z0-9_-]{16}[.]$ext"))
          file <- app.run(Request[IO](uri = Uri.unsafeFromString(url.stripPrefix("https://example.org/api"))))
          content <- file.body.compile.toVector
        yield
          assertEquals(file.status, Status.Ok)
          assertEquals(file.contentType.map(_.mediaType), Some(media))
          assertEquals(content, bytes)

  test("invalid uploads and missing files always get explicit HTTP failures"):
    withFiles: app =>
      def error(response: Response[IO], status: Status, code: String) =
        response.as[Json].map: json =>
          assertEquals(response.status, status)
          assertEquals(json.as[ErrorPayload].map(_.code), Right(code))
      for
        denied <- app.run(Request[IO](Method.POST, uri"/files/upload"))
        _ <- error(denied, Status.Forbidden, "AUTHORIZATION_FAILED")
        wrongField <- upload(app, "avatar", MediaType.image.png)
        _ <- error(wrongField, Status.BadRequest, "MISSING_FIELD")
        wrongType <- upload(app, "image", MediaType.text.plain)
        _ <- error(wrongType, Status.BadRequest, "INVALID_FILE_TYPE")
        _ <- assertIO(app.run(Request[IO](uri = uri"/files/1234567890123456.jpg")).map(_.status), Status.NotFound)
        _ <- assertIO(app.run(Request[IO](uri = uri"/files/avatar.txt")).map(_.status), Status.NotFound)
      yield ()

  test("unknown media are stored as binary files and cannot be served by the public image route"):
    Files[IO].tempDirectory.use: dir =>
      val store = LocalFileStorage.impl[IO](dir.toString)
      val app = FileRoutes.routes(store).orNotFound
      for
        name <- store.store(bytes.toArray, "application/octet-stream")
        _ = assert(name.endsWith(".bin"))
        _ <- assertIO(store.readBytes(name).map(_.map(_.toVector)), Some(bytes))
        _ <- assertIO(app.run(Request[IO](uri = Uri.unsafeFromString(s"/files/$name"))).map(_.status), Status.NotFound)
      yield ()
