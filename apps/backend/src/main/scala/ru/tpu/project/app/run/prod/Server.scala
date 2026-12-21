package ru.tpu.project.app.run.prod

import cats.effect.Async
import cats.effect.Resource
import cats.syntax.all.*
import com.comcast.ip4s.*
import fs2.Stream
import fs2.io.net.Network
import org.http4s.Uri
import org.http4s.ember.client.EmberClientBuilder
import org.http4s.ember.server.EmberServerBuilder
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger
import scala.annotation.unused
import scala.concurrent.duration.*

import ru.tpu.project.*
import ru.tpu.project.core.job.AdvanceProjectStatusJob
import ru.tpu.project.core.job.GenerateSprintsJob
import ru.tpu.project.core.job.SyncProjectSearchJob
import ru.tpu.project.core.job.UpdateUserDataJob
import ru.tpu.project.core.job.UpdateVectorsJob
import ru.tpu.project.infra.client.infinity.InfinityConfig
import ru.tpu.project.infra.client.meilisearch.MeilisearchConfig
import ru.tpu.project.infra.client.tpu.TPUAPIConfig

object ShowcasebackendServer:
  def run[F[_]: Async: Network]: F[Nothing] = {
    given Logger[F] = Slf4jLogger.getLogger[F]

    for {
      secrets <- Resource.eval(loadSecrets)
      (repoSecrets, modulesSecrets) = secrets
      httpClient <- EmberClientBuilder.default[F].build
      _ <- Resource.eval(Repository.migrate[F](repoSecrets))
      repo <- Repository.postgresTransactor[F](repoSecrets)
      modules <- ModulesBuilder.make[F](modulesSecrets, httpClient, repo)
      httpApp <- Resource.eval(HttpAppBuilder.build[F](modules))
      _ <- Resource.make(
        Async[F].start(
          Stream
            .awakeEvery[F](1.hour)
            .evalMap { _ =>
              UpdateUserDataJob.run(
                modules.oauthSessionRepo,
                modules.userRepo,
                modules.sessionRepo,
                modules.uniApiClient,
                modules.tokenEncryptor
              ).recoverWith { case e =>
                Logger[F].error(e)("Error running UpdateUserDataJob")
              }
            }
            .compile
            .drain
        )
      )(_ => Async[F].unit)
      _ <- Resource.make(
        Async[F].start(
          (Stream.emit(()) ++ Stream.awakeEvery[F](1.hour))
            .evalMap { _ =>
              SyncProjectSearchJob.run(
                modules.projectRepo,
                modules.projectSearchClient
              ).recoverWith { case e =>
                Logger[F].error(e)("Error running SyncProjectSearchJob")
              }
            }
            .compile
            .drain
        )
      )(_ => Async[F].unit)
      _ <- Resource.make(
        Async[F].start(
          (Stream.emit(()) ++ Stream.awakeEvery[F](5.minutes))
            .evalMap { _ =>
              UpdateVectorsJob.run(
                modules.projectRepo,
                modules.userRepo,
                modules.embeddingClient,
                modules.projectSearchClient
              ).recoverWith { case e =>
                Logger[F].error(e)("Error running UpdateVectorsJob")
              }
            }
            .compile
            .drain
        )
      )(_ => Async[F].unit)
      _ <- Resource.make(
        Async[F].start(
          (Stream.emit(()) ++ Stream.awakeEvery[F](24.hours))
            .evalMap { _ =>
              GenerateSprintsJob.run(modules.sprintRepo).recoverWith { case e =>
                Logger[F].error(e)("Error running GenerateSprintsJob")
              }
            }
            .compile
            .drain
        )
      )(_ => Async[F].unit)
      _ <- Resource.make(
        Async[F].start(
          (Stream.emit(()) ++ Stream.awakeDelay[F](delayUntilNextMidnight) ++ Stream.awakeEvery[F](24.hours))
            .evalMap { _ =>
              AdvanceProjectStatusJob.run(modules.projectRepo).recoverWith { case e =>
                Logger[F].error(e)("Error running AdvanceProjectStatusJob")
              }
            }
            .compile
            .drain
        )
      )(_ => Async[F].unit)
      _ <- EmberServerBuilder
        .default[F]
        .withHost(ipv4"0.0.0.0")
        .withPort(port"8080")
        .withHttpApp(httpApp)
        .build
    } yield ()
  }.useForever

  private def delayUntilNextMidnight: FiniteDuration =
    val now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC)
    val next = now.toLocalDate.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC)
    Duration(java.time.Duration.between(now, next).toMillis, scala.concurrent.duration.MILLISECONDS)

  @unused
  private def envOrWarn[F[_]: Async](
    name: String,
    default: String
  )(using
    logger: Logger[F]
  ): F[String] =
    sys.env.get(name) match
      case Some(value) => Async[F].pure(value)
      case None =>
        logger
          .warn(s"ATTENTION you are using DEFAULT value for $name: $default")
          .as(default)

  private def envOrFail[F[_]: Async](name: String): F[String] =
    sys.env.get(name) match
      case Some(value) => Async[F].pure(value)
      case None =>
        Async[F].raiseError(
          new IllegalStateException(
            s"Environment variable '$name' must be defined"
          )
        )

  def loadSecrets[F[_]: Async]: F[(Repository.Secrets, ModulesBuilder.Secrets)] =
    for {
      jdbc <- envOrFail("JDBC_DATABASE_URL")
      tokensKey <- envOrFail("TOKENS_SECRET_KEY")
      tokensEncryptionKey <- envOrFail("TOKENS_ENCRYPTION_KEY")
      apiDomain <- envOrFail("TPU_API_DOMAIN").map(
        Uri.unsafeFromString(_)
      )
      oauthDomain <- envOrFail("TPU_OAUTH_DOMAIN").map(
        Uri.unsafeFromString(_)
      )
      oauthRedirectUri <- envOrFail(
        "TPU_OAUTH_REDIRECT_URI"
      ).map(Uri.unsafeFromString(_))
      apiKey <- envOrFail("TPU_API_KEY")
      oAuthClientID <- envOrFail("TPU_OAUTH_CLIENT_ID")
      oAuthClientSecret <- envOrFail("TPU_OAUTH_CLIENT_SECRET")
      apiConfig = TPUAPIConfig(
        apiDomain,
        oauthDomain,
        oauthRedirectUri,
        apiKey,
        oAuthClientID,
        oAuthClientSecret
      )
      meiliHost <- envOrFail("MEILISEARCH_HOST").map(Uri.unsafeFromString(_))
      meiliKey <- envOrFail("MEILISEARCH_API_KEY")
      meiliConfig = MeilisearchConfig(meiliHost, meiliKey)
      infinityHost <- envOrFail("INFINITY_HOST").map(Uri.unsafeFromString(_))
      infinityConfig = InfinityConfig(infinityHost)
      uploadDir <- envOrFail("UPLOAD_DIR")
      publicBaseUrl <- envOrFail("PUBLIC_BASE_URL")
    } yield
      (
        Repository.Secrets(jdbc),
        ModulesBuilder.Secrets(tokensKey, tokensEncryptionKey, apiConfig, meiliConfig, infinityConfig, uploadDir, publicBaseUrl)
      )
