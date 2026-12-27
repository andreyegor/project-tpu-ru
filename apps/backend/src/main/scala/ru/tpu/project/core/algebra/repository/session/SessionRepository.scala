package ru.tpu.project.core.algebra.repository.session

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.session.*
import ru.tpu.project.core.domain.user.UserId

trait SessionRepository[F[_]]:
  def create(session: Session): EitherT[F, RepositoryError, Int]
  def findAndRevoke(
    hash: SessionRefreshTokenHash,
    owner: Option[UserId]
  ): EitherT[F, RepositoryError, Option[Session]]
  def revokeAll(userId: UserId): EitherT[F, RepositoryError, Int]
