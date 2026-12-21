package ru.tpu.project.core.algebra.repository.session

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.session.*

trait SessionRepository[F[_]]:
  def create(session: Session): EitherT[F, RepositoryError, Int]
  def findAndRevoke(
    hash: SessionRefreshTokenHash
  ): EitherT[F, RepositoryError, Option[Session]]
  def revokeAll(userId: ru.tpu.project.core.domain.user.UserId): EitherT[F, RepositoryError, Int]
