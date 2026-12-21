package ru.tpu.project.infra.crypto

import cats.effect.IO
import munit.CatsEffectSuite

import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.user.UserId

class SessionTokensSpec extends CatsEffectSuite:
  test("a token stored by one instance can be read by another configured with the same key"):
    val key = AesGcmTokenEncryptor.generate()
    val writer = AesGcmTokenEncryptor.impl(key)
    val reader = AesGcmTokenEncryptor.impl(key)
    val token = OAuthRefreshToken("тестовый токен 🔑")
    val stored = writer.encrypt(token)
    assertEquals(reader.decrypt(stored), token)
    assertNotEquals(writer.encrypt(token), stored)
    intercept[IllegalArgumentException](AesGcmTokenEncryptor.impl("not base64!"))

  test("a session identifies its subject and malformed access cookies are treated as absent"):
    val tokens = TokensBuilder.impl[IO]("local-test-only")
    for
      jwt <- tokens.buildAccessToken(UserId(93))
      _ <- assertIO(tokens.decodeAccessToken(jwt).value, Some(UserId(93)))
      _ <- assertIO(tokens.decodeAccessToken(SessionAccessToken("invalid")).value, None)
    yield assertNotEquals(tokens.buildRefreshToken, tokens.buildRefreshToken)
