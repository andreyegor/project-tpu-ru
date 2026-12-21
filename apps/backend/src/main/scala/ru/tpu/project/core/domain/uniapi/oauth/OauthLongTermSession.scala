package ru.tpu.project.core.domain.uniapi.oauth

import java.time.Duration
import java.time.Instant
import java.time.temporal.TemporalAmount

import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.domain.user.UserId

case class OauthLongTermSession(
  sessionId: OAuthSessionId,
  userId: UserId,
  encryptedToken: EncryptedOAuthRefreshToken,
  issuedAt: Instant,
  expiresAt: Instant,
  isRevoked: Boolean
):
  def isValid(now: Instant): Boolean =
    !isRevoked && expiresAt.compareTo(now) > 0

object OauthLongTermSession:
  def create(
    userId: UserId,
    encryptedToken: EncryptedOAuthRefreshToken,
    now: Instant,
    ttl: TemporalAmount = Duration.ofDays(7)
  ): OauthLongTermSession =
    new OauthLongTermSession(
      sessionId = OAuthSessionId.random,
      userId = userId,
      encryptedToken = encryptedToken,
      issuedAt = now,
      expiresAt = now.plus(ttl),
      isRevoked = false
    )

  def fromShortTerm(session: OauthShortTermSession, userId: UserId, ttl: TemporalAmount = Duration.ofDays(7))(tokenEncryptor: TokenEncryptor) =
    OauthLongTermSession.create(userId, tokenEncryptor.encrypt(session.refreshToken), session.issuedAt, ttl)
