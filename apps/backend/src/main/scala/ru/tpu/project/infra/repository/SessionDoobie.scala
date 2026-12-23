package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import ru.tpu.project.core.algebra.repository.session.SessionRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.session.Session
import ru.tpu.project.core.domain.session.SessionRefreshTokenHash
import ru.tpu.project.core.domain.user.UserId

object SessionDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): SessionRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new SessionRepository[F]:
      override def create(session: Session): EitherT[F, RepositoryError, Int] =
        runDoobie(sql"""
            INSERT INTO sessions (
            session_id, user_id, token_hash, issued_at, expires_at, is_revoked
            )
            VALUES (
            ${session.sessionId}, ${session.userId},
            ${session.tokenHash}, ${session.issuedAt},
            ${session.expiresAt}, ${session.isRevoked}
            )
            """.update.run)

      override def findAndRevoke(hash: SessionRefreshTokenHash, owner: Option[UserId]): EitherT[F, RepositoryError, Option[Session]] =
        val ownerFilter = owner.fold(Fragment.empty)(id => fr"AND user_id = $id")
        runDoobie(
          sql"""
            UPDATE sessions
            SET is_revoked = true
            WHERE token_hash = ${hash.value} AND is_revoked = false
            $ownerFilter
            RETURNING session_id, user_id, token_hash, issued_at, expires_at, is_revoked
          """
            .query[Session]
            .option
        )

      override def revokeAll(userId: UserId): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE sessions
            SET is_revoked = true
            WHERE user_id = ${userId.value} AND is_revoked = false
          """.update.run
        )
