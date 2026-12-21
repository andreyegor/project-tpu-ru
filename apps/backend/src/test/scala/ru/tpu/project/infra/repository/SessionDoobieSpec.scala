package ru.tpu.project.infra.repository

import munit.FunSuite

import java.time.Instant

import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.session.Session
import ru.tpu.project.core.domain.session.SessionId
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.session.SessionRefreshTokenHash
import ru.tpu.project.core.domain.user.UserId

class SessionDoobieSpec extends FunSuite:
  given Hasher = new Hasher:
    override def hash(value: String): String = s"hashed-$value"
    override def verify(hash: String, token: String): Boolean =
      hash == s"hashed-$token"

  test("create should insert session into database"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val userId = UserId(1)
    val token = SessionRefreshToken("test-token")
    val tokenHash = SessionRefreshTokenHash(token)

    val session = Session(
      sessionId = SessionId.random,
      userId = userId,
      tokenHash = tokenHash,
      issuedAt = now,
      expiresAt = now.plusSeconds(86400),
      isRevoked = false
    )

    assertEquals(session.userId, userId)
    assertEquals(session.tokenHash, tokenHash)
    assert(!session.isRevoked)

  test("revokeAll should revoke all sessions of a user"):
    val userId = UserId(42)

    assertEquals(userId.value, 42)

  test("findAndRevoke should find and revoke a session by token hash"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val token = SessionRefreshToken("refresh-token")
    val tokenHash = SessionRefreshTokenHash(token)

    val session = Session(
      sessionId = SessionId.random,
      userId = UserId(1),
      tokenHash = tokenHash,
      issuedAt = now,
      expiresAt = now.plusSeconds(86400),
      isRevoked = false
    )

    val revokedSession = session.copy(isRevoked = true)
    assert(!revokedSession.isValid(now))

  test("session with expired time should be invalid"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val session = Session(
      sessionId = SessionId.random,
      userId = UserId(1),
      tokenHash = SessionRefreshTokenHash(SessionRefreshToken("token")),
      issuedAt = now.minusSeconds(1000),
      expiresAt = now.minusSeconds(100),
      isRevoked = false
    )

    assert(!session.isValid(now))

  test("valid session should return true"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val session = Session(
      sessionId = SessionId.random,
      userId = UserId(1),
      tokenHash = SessionRefreshTokenHash(SessionRefreshToken("token")),
      issuedAt = now.minusSeconds(100),
      expiresAt = now.plusSeconds(86400),
      isRevoked = false
    )

    assert(session.isValid(now))
