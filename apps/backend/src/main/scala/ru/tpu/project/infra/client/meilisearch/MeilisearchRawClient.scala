package ru.tpu.project.infra.client.meilisearch

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import io.circe.Json
import org.http4s.*
import org.http4s.circe.*
import org.http4s.client.Client
import org.typelevel.ci.CIStringSyntax
import org.typelevel.log4cats.Logger

import ru.tpu.project.core.domain.error.ClientError

trait MeilisearchRawClient[F[_]]:
  def postDocuments(index: String, body: Json, primaryKey: Option[String] = None): EitherT[F, ClientError, Unit]
  def deleteDocument(index: String, id: String): EitherT[F, ClientError, Unit]
  def search(index: String, body: Json): EitherT[F, ClientError, Json]
  def patchSettings(index: String, body: Json): F[Unit]
  def getStats(index: String): EitherT[F, ClientError, Json]
  def getDocuments(index: String, offset: Int, limit: Int, fields: List[String]): EitherT[F, ClientError, Json]

object MeilisearchRawClient:
  def impl[F[_]: Async](
    config: MeilisearchConfig,
    httpClient: Client[F]
  )(using Logger[F]
  ): MeilisearchRawClient[F] = new MeilisearchRawClient[F]:

    private val authHeader = Header.Raw(ci"Authorization", s"Bearer ${config.apiKey}")
    private val baseUri = config.host / "indexes"

    override def postDocuments(index: String, body: Json, primaryKey: Option[String] = None): EitherT[F, ClientError, Unit] =
      val uri = primaryKey.fold(baseUri / index / "documents")(pk => (baseUri / index / "documents").withQueryParam("primaryKey", pk))
      runVoid(Request[F](Method.POST, uri)
        .withHeaders(authHeader)
        .withEntity(body))

    override def deleteDocument(index: String, id: String): EitherT[F, ClientError, Unit] =
      runVoid(Request[F](Method.DELETE, baseUri / index / "documents" / id)
        .withHeaders(authHeader))

    override def search(index: String, body: Json): EitherT[F, ClientError, Json] =
      EitherT(httpClient.run(
        Request[F](Method.POST, baseUri / index / "search")
          .withHeaders(authHeader)
          .withEntity(body)
      ).use { resp =>
        if resp.status.isSuccess then resp.as[Json].map(Right(_))
        else
          val err = ClientError.UnexpectedStatus("MEILI_ERROR", s"Meilisearch search responded with ${resp.status}")
          Logger[F].error(err.msg) >> Async[F].pure(Left(err))
      }.handleErrorWith(toTimeout))

    override def patchSettings(index: String, body: Json): F[Unit] =
      httpClient.run(
        Request[F](Method.PATCH, baseUri / index / "settings")
          .withHeaders(authHeader)
          .withEntity(body)
      ).use { resp =>
        if resp.status.isSuccess then Async[F].unit
        else Logger[F].warn(s"Meilisearch patchSettings responded with ${resp.status}")
      }.handleErrorWith { e =>
        Logger[F].error(e)("Failed to patch Meilisearch settings")
      }

    override def getStats(index: String): EitherT[F, ClientError, Json] =
      EitherT(httpClient.run(
        Request[F](Method.GET, baseUri / index / "stats")
          .withHeaders(authHeader)
      ).use { resp =>
        if resp.status.isSuccess then resp.as[Json].map(Right(_))
        else
          val err = ClientError.UnexpectedStatus("MEILI_ERROR", s"Meilisearch stats responded with ${resp.status}")
          Logger[F].error(err.msg) >> Async[F].pure(Left(err))
      }.handleErrorWith(toTimeout))

    override def getDocuments(index: String, offset: Int, limit: Int, fields: List[String]): EitherT[F, ClientError, Json] =
      val uri = (baseUri / index / "documents")
        .withQueryParam("offset", offset.toString)
        .withQueryParam("limit", limit.toString)
        .withQueryParam("fields", fields.mkString(","))
      EitherT(httpClient.run(
        Request[F](Method.GET, uri).withHeaders(authHeader)
      ).use { resp =>
        if resp.status.isSuccess then resp.as[Json].map(Right(_))
        else
          val err = ClientError.UnexpectedStatus("MEILI_ERROR", s"Meilisearch getDocuments responded with ${resp.status}")
          Logger[F].error(err.msg) >> Async[F].pure(Left(err))
      }.handleErrorWith(toTimeout))

    private def runVoid(req: Request[F]): EitherT[F, ClientError, Unit] =
      EitherT(httpClient.run(req).use { resp =>
        if resp.status.isSuccess then Async[F].pure(Right(()))
        else
          val err = ClientError.UnexpectedStatus(
            "MEILI_ERROR",
            s"Meilisearch ${req.method} ${req.uri.path} responded with ${resp.status}"
          )
          Logger[F].error(err.msg) >> Async[F].pure(Left(err))
      }.handleErrorWith(toTimeout))

    private def toTimeout[A](e: Throwable): F[Either[ClientError, A]] =
      val err = ClientError.Timeout("MEILI_TIMEOUT", e.getMessage)
      Logger[F].error(e)("Meilisearch request failed") >> Async[F].pure(Left(err))
