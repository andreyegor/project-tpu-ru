package ru.tpu.project.app.run.local

import cats.effect.Async
import cats.effect.Resource
import cats.effect.Sync
import cats.syntax.all.*
import doobie.hikari.HikariTransactor
import doobie.util.ExecutionContexts
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.output.MigrateResult

object Repository:
  def postgresTransactor[F[_]: Async](
    secrets: Secrets
  ): Resource[F, HikariTransactor[F]] =
    for {
      ce <- ExecutionContexts.fixedThreadPool[F](32)
      xa <- HikariTransactor.newHikariTransactor[F](
        "org.postgresql.Driver",
        secrets.jdbc,
        null,
        null,
        ce
      )
    } yield xa

  def migrate[F[_]: Sync](secrets: Secrets): F[MigrateResult] =
    for {
      flyway <- Sync[F].blocking(
        Flyway.configure
          .dataSource(secrets.jdbc, null, null)
          .load()
      )
      migrated <- Sync[F].blocking(flyway.migrate())
    } yield migrated

  case class Secrets(
    jdbc: String
  )
