package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*

import ru.tpu.project.core.algebra.repository.settings.SettingsRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.settings.ModerationMode

object SettingsDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): SettingsRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new SettingsRepository[F]:
      override def getModerationMode: EitherT[F, RepositoryError, ModerationMode] =
        val query = sql"SELECT value FROM system_settings WHERE key = 'moderation_mode'"
          .query[String]
          .option
        runDoobie(query).map:
          case Some(v) => ModerationMode.fromString(v).getOrElse(ModerationMode.KPP)
          case None => ModerationMode.KPP

      override def setModerationMode(mode: ModerationMode): EitherT[F, RepositoryError, Unit] =
        val query = sql"""
          INSERT INTO system_settings (key, value)
          VALUES ('moderation_mode', ${mode.str})
          ON CONFLICT (key) DO UPDATE SET value = ${mode.str}
        """.update.run.void
        runDoobie(query)
