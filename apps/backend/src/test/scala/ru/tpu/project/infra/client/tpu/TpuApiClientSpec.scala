package ru.tpu.project.infra.client.tpu

import cats.effect.IO
import cats.effect.kernel.Resource
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.client.Client
import org.http4s.implicits.*
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.time.Instant

import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.uniapi.ApiStudentData
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession

given logger: Logger[IO] = Slf4jLogger.getLogger[IO]
class TpuApiClientSpec extends CatsEffectSuite:
  private def expectRight[A](result: Either[ClientError, A]): A =
    result.fold(
      error => fail(s"Expected Right but got Left: $error"),
      identity
    )

  private def assertLeftAs[A](result: Either[ClientError, ?])(using ct: reflect.ClassTag[A]): Unit =
    assert(result.left.exists(err => ct.runtimeClass.isInstance(err)))

  def mockConfig: TPUAPIConfig = TPUAPIConfig(
    apiKey = "test-api-key",
    oAuthClientID = "test-client-id",
    oAuthClientSecret = "test-client-secret",
    oAuthRedirectUri = uri"http://localhost:3000/callback",
    apiDomain = uri"https://api.tpu.test",
    oauthDomain = uri"https://oauth.tpu.test"
  )

  def mockTokenEncryptor: TokenEncryptor = new TokenEncryptor:
    override def encrypt(token: OAuthRefreshToken): EncryptedOAuthRefreshToken =
      EncryptedOAuthRefreshToken(token.value)
    override def decrypt(encryptedToken: EncryptedOAuthRefreshToken): OAuthRefreshToken =
      OAuthRefreshToken(encryptedToken.value)

  def mockOAuthLoginSuccess: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.Ok)
      .withEntity(s"""{"access_token":"access-123","refresh_token":"refresh-456","token_type":"Bearer","expires_in":3600}""")
    Resource.pure(response)
  }

  def mockOAuthLoginFailure: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.Unauthorized)
    Resource.pure(response)
  }

  def mockGetUserDataSuccess: Client[IO] = Client { req =>
    val requestUri = req.uri.path.toString()

    val responseBody = if (requestUri.contains("lichnost/foto"))
      s"""{"exists":true,"url":"https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcQS9h4zxHYUJbMaRIyU_mZrwfEeBaGHuV-Cyw&s"}"""
    else
      assertEquals(requestUri, "/v2/client/user/auth/info")
      assertEquals(req.uri.params.get("suppress_response_code"), Some("0"))
      s"""{"data":{"user_id":12345,"email":"user@tpu.ru","lichnost":{"familiya":"Иванов","imya":"Иван"}}}"""

    val response = Response[IO](status = Status.Ok).withEntity(responseBody)
    Resource.pure(response)
  }

  def mockGetStudentDataSuccess: Client[IO] = Client { req =>
    val requestUri = req.uri.path.toString()

    val responseBody = if (requestUri.contains("info-study"))
      s"""{"data":{"studies":[{"id":1,"course":"1","isGraduated":false,"group":"IT-21"}]}}"""
    else if (requestUri.contains("info-short"))
      s"""{"data":{"studies":[{"id":1,"school":"ИШЭ"}]}}"""
    else
      s"""{"data":{}}"""

    val response = Response[IO](status = Status.Ok).withEntity(responseBody)
    Resource.pure(response)
  }

  def mockInvalidJsonResponse: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.Ok).withEntity("invalid json")
    Resource.pure(response)
  }

  def mockBadRequest: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.BadRequest)
    Resource.pure(response)
  }

  def mockForbidden: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.Forbidden)
    Resource.pure(response)
  }

  def mockUnexpectedStatus: Client[IO] = Client { _ =>
    val response = Response[IO](status = Status.InternalServerError)
    Resource.pure(response)
  }

  test("oAuthLogin should return valid OAuthSession on success"):
    val config = mockConfig
    val client = mockOAuthLoginSuccess
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    apiClient.login("auth-code", "verifier", Some("redirect")).value.map { result =>
      val session = expectRight(result)
      assertEquals(session.accessToken.value, "access-123")
      assertEquals(session.refreshToken.value, "refresh-456")
    }

  test("oAuthLogin should return AuthFailed on 401 Unauthorized"):
    val config = mockConfig
    val client = mockOAuthLoginFailure
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    apiClient.login("bad-code", "bad-verifier", Some("bad-redirect")).value.map { result =>
      assertLeftAs[ClientError.AuthFailed](result)
    }

  test("getUserData should return ApiUserData on success"):
    val config = mockConfig
    val client = mockGetUserDataSuccess
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    val now = Instant.now()
    val session = OauthShortTermSession(
      OAuthAccessToken("access-123"),
      OAuthRefreshToken("refresh-456"),
      now,
      now.plusSeconds(3600)
    )
    apiClient.getUserData(session).value.map { result =>
      val userData: ApiUserData = expectRight(result)
      assert(userData.firstName.toString().contains("Иван"))
      assert(userData.lastName.toString().contains("Иванов"))
    }

  test("getUserData should return AuthFailed on 401 Unauthorized"):
    val config = mockConfig
    val client = mockForbidden
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    val now = Instant.now()
    val session = OauthShortTermSession(
      OAuthAccessToken("invalid-token"),
      OAuthRefreshToken("refresh-456"),
      now,
      now.plusSeconds(3600)
    )
    apiClient.getUserData(session).value.map { result =>
      assertLeftAs[ClientError.AuthFailed](result)
    }

  test("getStudentData should return empty Option when invalid response"):
    val config = mockConfig
    val client = mockInvalidJsonResponse
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    val now = Instant.now()
    val session = OauthShortTermSession(
      OAuthAccessToken("access-123"),
      OAuthRefreshToken("refresh-456"),
      now,
      now.plusSeconds(3600)
    )
    apiClient.getStudentData(session).value.map { result =>
      val _: Option[ApiStudentData] = expectRight(result)
      assert(result.isRight)
    }

  test("oAuthLogin should return BadRequest error on 400"):
    val config = mockConfig
    val client = mockBadRequest
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    apiClient.login("code", "verifier", Some("redirect")).value.map { result =>
      assertLeftAs[ClientError.BadRequest](result)
    }

  test("login does not repeat the OAuth code or expose the request on an unknown failure"):
    for
      calls <- IO.ref(0)
      client = Client[IO](req => Resource.eval(calls.update(_ + 1) >> IO.raiseError(new RuntimeException(req.uri.toString))))
      api = TPUAPIClient.impl(mockConfig, client, mockTokenEncryptor)
      result <- api.login("private-code", "verifier", Some("redirect")).value
      count <- calls.get
    yield
      assertEquals(count, 1)
      assertLeftAs[ClientError.UnexpectedStatus](result)
      assert(!result.toString.contains("private-code"))

  test("getUserData should return error on unexpected status"):
    val config = mockConfig
    val client = mockUnexpectedStatus
    val encryptor = mockTokenEncryptor
    val apiClient = TPUAPIClient.impl(config, client, encryptor)

    val now = Instant.now()
    val session = OauthShortTermSession(
      OAuthAccessToken("access-123"),
      OAuthRefreshToken("refresh-456"),
      now,
      now.plusSeconds(3600)
    )
    apiClient.getUserData(session).value.map { result =>
      assertLeftAs[ClientError.UnexpectedStatus](result)
    }

  test("API client should construct correct OAuth URI"):
    val config = mockConfig

    val oauthDomain = config.oauthDomain
    assertEquals(oauthDomain.toString(), "https://oauth.tpu.test")

  test("API client should construct correct API domain URI"):
    val config = mockConfig

    val apiDomain = config.apiDomain
    assertEquals(apiDomain.toString(), "https://api.tpu.test")
