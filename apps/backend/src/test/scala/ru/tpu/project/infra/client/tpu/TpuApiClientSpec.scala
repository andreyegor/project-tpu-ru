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

  private val localSession =
    OauthShortTermSession.create(OAuthAccessToken("access"), OAuthRefreshToken("refresh"), Instant.EPOCH)

  private def infoClient(studies: List[String], departments: List[(Int, Int)]): Client[IO] =
    val short = departments.map { case (id, school) =>
      s"""{"id":$id,"department_id":$school,"department":"Школа"}"""
    }
    Client.fromHttpApp(HttpApp[IO] { req =>
      val entries = if req.uri.path.renderString.endsWith("info-short") then short else studies
      IO.pure(Response[IO](Status.Ok).withEntity(s"""{"data":{"studies":[${entries.mkString(",")}]}}"""))
    })

  private def study(id: Int, course: Int, length: Int = 4, graduation: Int = 2099): String =
    s"""{"id":$id,"gruppa":{"id":$id,"title":"Группа $id","is_elder":false},"study":{
      "current":{"course":$course,"semester":1},"quantity":{"course":$length,"semester":${length * 2}},
      "years":{"admission":${graduation - length},"graduation":$graduation}}}"""

  test("student data joins studies by ID and selects the latest active record with a known course and school"):
    import ru.tpu.project.core.domain.user.roles.student.{Course, School}
    val records = List(study(3, 3), study(2, 1), study(4, 4, graduation = 2001), study(5, 0), study(6, 2), study(7, 1))
    val departments = List(7 -> -1, 5 -> 7950, 4 -> 7950, 2 -> 8021, 3 -> 7950, 1 -> 8021)
    val client = TPUAPIClient.impl(mockConfig, infoClient(records, departments), mockTokenEncryptor)
    client.getStudentData(localSession).value.map: result =>
      val data = expectRight(result).getOrElse(fail("Missing student"))
      assertEquals(data.group.value, "Группа 3")
      assertEquals(data.school, School.ISHITR)
      assertEquals(data.course, Course.Third)

  test("only TPU departments with a known ID confer a school, regardless of the department label"):
    import cats.syntax.all.*
    import ru.tpu.project.core.domain.user.roles.student.School
    val expected = Map(
      9171 -> School.BS, 9151 -> School.PISH, 7950 -> School.ISHITR, 7976 -> School.ISHNKB,
      7870 -> School.ISHNPT, 8082 -> School.ISPR, 8021 -> School.ISHE, 7863 -> School.IYATS,
      8118 -> School.ISHFVP, 8120 -> School.ISHKBMT, 9222 -> School.SHON
    )
    (0 :: expected.keys.toList).traverse_ : department =>
      val http = infoClient(List(study(1, 1)), List(1 -> department))
      val client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
      client.getStudentData(localSession).value.map: result =>
        assertEquals(expectRight(result).map(_.school), expected.get(department), s"Department $department")

  test("a former student's data does not grant an active student role"):
    val http = infoClient(List(study(1, 4, graduation = 2005)), List(1 -> 7950))
    val client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
    assertIO(client.getStudentData(localSession).value, Right(None))

  import ru.tpu.project.core.domain.user.roles.student.Course
  List(
    (1, 2, Course.FirstMag), (2, 2, Course.SecondMag),
    (1, 4, Course.First), (2, 4, Course.Second), (3, 4, Course.Third), (4, 4, Course.Fourth),
    (5, 6, Course.Fifth), (6, 6, Course.Sixth)
  ).foreach: (year, length, expected) =>
    test(s"study year $year of $length maps to ${expected.name}"):
      val http = infoClient(List(study(1, year, length)), List(1 -> 7950))
      val client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
      assertIO(client.getStudentData(localSession).value.map(expectRight(_).map(_.course)), Some(expected))

  test("student endpoints propagate upstream authentication failures instead of returning a missing role"):
    val client = TPUAPIClient.impl(mockConfig, mockForbidden, mockTokenEncryptor)
    client.getStudentData(localSession).value.map(assertLeftAs[ClientError.AuthFailed](_))

  test("login falls back to the configured callback, refresh uses the long session and logout uses the new access token"):
    import org.http4s.headers.Authorization
    import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
    import ru.tpu.project.core.domain.user.UserId
    val http = Client.fromHttpApp(HttpApp[IO] { req =>
      val body = req.uri.path.renderString match
        case "/access_token" =>
          assertEquals(req.uri.params("redirect_uri"), mockConfig.oAuthRedirectUri.renderString)
          assertEquals(req.uri.params("code_verifier"), "local-verifier")
          """{"access_token":"first","refresh_token":"old"}"""
        case "/v2/auth/token" =>
          assertEquals(req.method, Method.PUT)
          assertEquals(req.uri.params("refresh_token"), "old")
          """{"body":{"token":"next","refresh_token":"updated"}}"""
        case "/v2/auth/logout" =>
          assertEquals(req.method, Method.POST)
          assertEquals(req.headers.get[Authorization], Some(Authorization(Credentials.Token(AuthScheme.Bearer, "next"))))
          "null"
        case other => fail(s"Unexpected endpoint $other")
      IO.pure(Response[IO](Status.Ok).withEntity(body))
    })
    val client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
    for
      first <- client.login("local-code", "local-verifier", None).value.map(expectRight)
      session = OauthLongTermSession.fromShortTerm(first, UserId(2))(mockTokenEncryptor)
      refreshed <- client.refresh(session).value.map(expectRight)
      _ = assertEquals(refreshed.refreshToken.value, "updated")
      _ = assert(refreshed.isValid(refreshed.issuedAt))
      _ <- assertIO(client.logout(refreshed).value, Right(()))
    yield ()

  test("connection timeouts retry twice, an unavailable provider does not loop indefinitely"):
    import cats.effect.Ref
    for
      attempts <- Ref.of[IO, Int](0)
      http = Client.fromHttpApp(HttpApp[IO] { _ =>
        attempts.update(_ + 1) *> IO.raiseError[Response[IO]](new java.net.SocketTimeoutException("test"))
      })
      client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
      result <- client.logout(localSession).value
      _ = assertLeftAs[ClientError.Timeout](result)
      _ <- assertIO(attempts.get, 3)
    yield ()

  test("an error on the second student endpoint does not become a missing enrolment"):
    val http = Client.fromHttpApp(HttpApp[IO]: req =>
      if req.uri.path.renderString.endsWith("info-short") then IO.pure(Response[IO](Status.Forbidden))
      else IO.pure(Response[IO](Status.Ok).withEntity(s"""{"data":{"studies":[${study(1, 1)}]}}"""))
    )
    val api = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
    api.getStudentData(localSession).value.map: result =>
      assertEquals(result.left.map(_.code), Left("UPSTREAM_AUTH_FAILED"))

  test("a transient gateway error is retried and a successful response stops the retry loop"):
    import cats.effect.Ref
    for
      attempts <- Ref.of[IO, Int](0)
      http = Client.fromHttpApp(HttpApp[IO]: _ =>
        attempts.getAndUpdate(_ + 1).map: number =>
          if number == 0 then Response[IO](Status.ServiceUnavailable)
          else Response[IO](Status.Ok).withEntity("""{"access_token":"access","refresh_token":"refresh"}""")
      )
      client = TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor)
      result <- client.login("code", "verifier", None).value
      _ = assertEquals(expectRight(result).accessToken.value, "access")
      _ <- assertIO(attempts.get, 2)
    yield ()

  test("unexpected transport faults stay distinct from invalid provider payloads"):
    def login(e: Throwable) =
      val http = Client.fromHttpApp(HttpApp[IO](_ => IO.raiseError(e)))
      TPUAPIClient.impl(mockConfig, http, mockTokenEncryptor).login("code", "verifier", None).value
    val error = new IllegalStateException("transport failed")
    for
      wrongBody <- login(MalformedMessageBodyFailure("bad JSON"))
      _ = assertEquals(wrongBody.left.map(_.code), Left("UPSTREAM_INVALID_JSON"))
      _ <- assertIO(login(error).attempt, Left(error))
    yield ()
