package ru.tpu.project.core.domain.session

import java.time.Duration
import java.time.Instant
import java.time.temporal.TemporalAmount

import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.user.UserId

case class Session(
  sessionId: SessionId,
  userId: UserId,
  tokenHash: SessionRefreshTokenHash,
  issuedAt: Instant,
  expiresAt: Instant,
  isRevoked: Boolean
):
  def isValid(now: Instant): Boolean =
    !isRevoked && expiresAt.compareTo(now) > 0

object Session:
  def create(
    userId: UserId,
    token: SessionRefreshToken,
    now: Instant,
    ttl: TemporalAmount = Duration.ofDays(31)
  )(using Hasher
  ): Session =
    new Session(
      sessionId = SessionId.random,
      userId = userId,
      tokenHash = SessionRefreshTokenHash(token),
      issuedAt = now,
      expiresAt = now.plus(ttl),
      isRevoked = false
    )
