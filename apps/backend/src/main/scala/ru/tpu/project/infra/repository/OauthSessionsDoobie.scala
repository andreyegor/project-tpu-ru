package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.user.UserId

object OauthSessionsDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): OauthSessionRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new OauthSessionRepository[F]:
      override def create(session: OauthLongTermSession): EitherT[F, RepositoryError, Int] =
        runDoobie(sql"""
            INSERT INTO oauth_sessions (
            session_id, user_id, encrypted_token, issued_at, expires_at, is_revoked
            )
            VALUES (
            ${session.sessionId}, ${session.userId},
            ${session.encryptedToken}, ${session.issuedAt},
            ${session.expiresAt}, ${session.isRevoked}
            )
            """.update.run)

      override def findNewestOlderThanAndRevoke(
        days: Long,
        now: Instant
      ): EitherT[F, RepositoryError, List[(UserId, OauthLongTermSession)]] =
        val cutoff = now.minusSeconds(days * 24 * 60 * 60)
        runDoobie(
          for {
            sessions <- sql"""
              SELECT session_id, user_id, encrypted_token, issued_at, expires_at, is_revoked
              FROM (
                SELECT DISTINCT ON (user_id) session_id, user_id, encrypted_token, issued_at, expires_at, is_revoked
                FROM oauth_sessions
                WHERE is_revoked = false
                ORDER BY user_id, issued_at DESC
              ) newest
              WHERE issued_at <= $cutoff
            """
              .query[OauthLongTermSession]
              .to[List]
            _ <- sql"""
              UPDATE oauth_sessions
              SET is_revoked = true
              WHERE is_revoked = false
              AND user_id IN (
                SELECT user_id
                FROM (
                  SELECT DISTINCT ON (user_id) user_id, issued_at
                  FROM oauth_sessions
                  WHERE is_revoked = false
                  ORDER BY user_id, issued_at DESC
                ) newest
                WHERE issued_at <= $cutoff
              )
            """
              .update
              .run
          } yield sessions.map { session => (session.userId, session) }
        )

      override def findLastByUserId(userId: UserId): EitherT[F, RepositoryError, Option[OauthLongTermSession]] =
        runDoobie(
          sql"""
            SELECT session_id, user_id, encrypted_token, issued_at, expires_at, is_revoked
            FROM oauth_sessions
            WHERE user_id = ${userId.value}
            AND is_revoked = false
            ORDER BY issued_at DESC
            LIMIT 1
          """
            .query[OauthLongTermSession]
            .option
        )
