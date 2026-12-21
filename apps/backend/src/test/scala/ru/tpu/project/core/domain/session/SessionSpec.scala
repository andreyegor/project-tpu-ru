package ru.tpu.project.core.domain.session

import munit.FunSuite

import java.time.Instant

import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.user.UserId

class SessionSpec extends FunSuite:
  given Hasher = new Hasher:
    override def hash(value: String): String = s"hashed-$value"
    override def verify(hash: String, token: String): Boolean =
      hash == s"hashed-$token"

  private val tokenHash =
    SessionRefreshTokenHash(SessionRefreshToken("token"))

  test("isValid returns true when not revoked and not expired"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val session = Session(
      SessionId.random,
      UserId(1),
      tokenHash,
      issuedAt = now.minusSeconds(10),
      expiresAt = now.plusSeconds(10),
      isRevoked = false
    )

    assert(session.isValid(now))

  test("isValid returns false when revoked"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val session = Session(
      SessionId.random,
      UserId(1),
      tokenHash,
      issuedAt = now.minusSeconds(10),
      expiresAt = now.plusSeconds(10),
      isRevoked = true
    )

    assert(!session.isValid(now))

  test("isValid returns false when expired"):
    val now = Instant.parse("2024-01-01T00:00:00Z")
    val session = Session(
      SessionId.random,
      UserId(1),
      tokenHash,
      issuedAt = now.minusSeconds(20),
      expiresAt = now.minusSeconds(1),
      isRevoked = false
    )

    assert(!session.isValid(now))
