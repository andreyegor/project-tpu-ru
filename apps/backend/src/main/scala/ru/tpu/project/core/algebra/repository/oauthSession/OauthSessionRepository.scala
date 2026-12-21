package ru.tpu.project.core.algebra.repository.oauthSession

import cats.data.EitherT

import java.time.Instant

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.user.UserId

trait OauthSessionRepository[F[_]]:
  def create(session: OauthLongTermSession): EitherT[F, RepositoryError, Int]
  def findNewestOlderThanAndRevoke(
    days: Long,
    now: Instant
  ): EitherT[F, RepositoryError, List[(UserId, OauthLongTermSession)]]
  def findLastByUserId(userId: UserId): EitherT[F, RepositoryError, Option[OauthLongTermSession]]
