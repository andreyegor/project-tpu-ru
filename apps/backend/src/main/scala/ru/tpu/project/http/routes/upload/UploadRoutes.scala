package ru.tpu.project.http.routes.upload

import cats.effect.Async
import cats.syntax.all.*
import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import org.http4s.*
import org.http4s.circe.CirceEntityEncoder.*
import org.http4s.dsl.Http4sDsl
import org.http4s.multipart.Multipart
import sttp.tapir.AnyEndpoint
import sttp.tapir.Schema
import sttp.tapir.endpoint
import sttp.tapir.json.circe.jsonBody
import sttp.tapir.statusCode
import sttp.tapir.stringToPath

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.storage.FileStorage
import ru.tpu.project.core.domain.error.ErrorPayload
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.http.middleware.AuthenticationMiddleware

case class UploadResponse(url: String)
object UploadResponse:
  given Encoder[UploadResponse] = deriveEncoder
  given Decoder[UploadResponse] = deriveDecoder
  given Schema[UploadResponse] = Schema.derived

object UploadRoutes:
  val uploadEndpoint: AnyEndpoint = endpoint.post
    .in("files" / "upload")
    .out(jsonBody[UploadResponse].description("URL загруженного изображения"))
    .errorOut(statusCode.and(jsonBody[ErrorPayload]))
    .tag("files")

  def authedEndpoints: List[AnyEndpoint] = List(uploadEndpoint)

  def routes[F[_]: Async](
    fileStorage: FileStorage[F],
    publicBaseUrl: String,
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val dsl = new Http4sDsl[F] {}
    import dsl.*

    HttpRoutes.of[F]:
      case req @ POST -> Root / "files" / "upload" =>
        val cookieToken = req.cookies
          .find(_.name == "accessToken")
          .map(c => SessionAccessToken(c.content))

        AuthenticationMiddleware.securityLogic(tokensBuilder)(cookieToken).flatMap:
          case Left((status, payload)) =>
            Response[F](Status.fromInt(status.code).getOrElse(Status.Unauthorized))
              .withEntity(payload)
              .pure[F]

          case Right(_) =>
            req.decode[Multipart[F]] { multipart =>
              multipart.parts.find(_.name.contains("image")) match
                case None =>
                  BadRequest(ErrorPayload("MISSING_FIELD", "Missing 'image' part"))
                case Some(part) =>
                  val contentType = part.headers
                    .get[org.http4s.headers.`Content-Type`]
                    .map(ct => s"${ct.mediaType.mainType}/${ct.mediaType.subType}")
                    .getOrElse("application/octet-stream")
                  if !allowedTypes.contains(contentType) then
                    BadRequest(ErrorPayload("INVALID_FILE_TYPE", "Only JPEG, PNG, GIF and WebP images are allowed"))
                  else
                    part.body.compile.toVector.map(_.toArray).flatMap { bytes =>
                      fileStorage
                        .store(bytes, contentType)
                        .flatMap(filename => Ok(UploadResponse(s"$publicBaseUrl/api/files/$filename")))
                    }
            }

  private val allowedTypes = Set("image/jpeg", "image/png", "image/gif", "image/webp")
