package ru.tpu.project.core.algebra.repository.settings

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.settings.ModerationMode

trait SettingsRepository[F[_]]:
  def getModerationMode: EitherT[F, RepositoryError, ModerationMode]
  def setModerationMode(mode: ModerationMode): EitherT[F, RepositoryError, Unit]
