package ru.tpu.project.core.domain.uniapi.oauth

import java.time.Instant

case class OauthShortTermSession(
  accessToken: OAuthAccessToken,
  refreshToken: OAuthRefreshToken,
  issuedAt: Instant,
  expiresAt: Instant
):
  def isValid(now: Instant): Boolean =
    expiresAt.compareTo(now) > 0

object OauthShortTermSession:
  def create(
    accessToken: OAuthAccessToken,
    refreshToken: OAuthRefreshToken,
    now: Instant,
    ttlSeconds: Int = 24 * 60 * 60,
  ): OauthShortTermSession =
    new OauthShortTermSession(
      accessToken = accessToken,
      refreshToken = refreshToken,
      issuedAt = now,
      expiresAt = now.plusSeconds(ttlSeconds)
    )
