package ru.tpu.project.infra.client.infinity

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import io.circe.Decoder
import io.circe.Encoder
import io.circe.Json
import io.circe.syntax.*
import org.http4s.*
import org.http4s.circe.CirceEntityDecoder.circeEntityDecoder
import org.http4s.circe.jsonEncoder
import org.http4s.client.Client
import org.typelevel.log4cats.Logger

import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

import ru.tpu.project.core.algebra.client.embedding.EmbeddingClient
import ru.tpu.project.core.domain.error.ClientError

object InfinityEmbeddingClient:

  private case class EmbedRequest(input: List[String], model: String) derives Encoder.AsObject
  private case class EmbedData(embedding: List[Double], index: Int) derives Decoder
  private case class EmbedResponse(data: List[EmbedData]) derives Decoder

  def impl[F[_]: Async](
    config: InfinityConfig,
    httpClient: Client[F]
  )(using Logger[F]
  ): EmbeddingClient[F] = new EmbeddingClient[F]:

    private val embedUri = config.host / "embeddings"

    override def embed(texts: List[String]): EitherT[F, ClientError, List[Array[Double]]] =
      val body: Json = EmbedRequest(texts, config.model).asJson
      EitherT(
        httpClient
          .run(
            Request[F](Method.POST, embedUri)
              .withEntity(body)(using jsonEncoder[F])
          )
          .use { resp =>
            if resp.status.isSuccess then
              resp
                .as[EmbedResponse]
                .map(r => Right(r.data.sortBy(_.index).map(d => d.embedding.toArray)))
            else
              val err = ClientError.UnexpectedStatus(
                "INFINITY_ERROR",
                s"Infinity embedding responded with ${resp.status}"
              )
              Logger[F].error(err.msg) >> Async[F].pure(Left(err))
          }
          .handleErrorWith {
            case _: TimeoutException | _: SocketTimeoutException | _: SocketException =>
              val err = ClientError.Timeout("INFINITY_TIMEOUT", "Connection to Infinity embedding server timed out")
              Logger[F].error(err.msg) >> Async[F].pure(Left(err))
            case _: org.http4s.MalformedMessageBodyFailure =>
              val err = ClientError.InvalidJson("INFINITY_INVALID_JSON", "Failed to parse response from Infinity embedding server")
              Logger[F].error(err.msg) >> Async[F].pure(Left(err))
            case e =>
              Logger[F].error(e)("Infinity embedding request failed") >> Async[F].raiseError(e)
          }
      )
