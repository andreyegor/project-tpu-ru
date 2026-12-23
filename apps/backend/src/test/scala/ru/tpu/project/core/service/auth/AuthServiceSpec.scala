package ru.tpu.project.core.service.auth

import cats.data.EitherT
import cats.effect.IO
import cats.syntax.all.*
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.implicits.*
import org.typelevel.ci.CIStringSyntax

import java.time.Instant

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.algebra.repository.session.SessionRepository
import ru.tpu.project.core.algebra.repository.user.FindUserPayload
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.session.Session
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.session.SessionRefreshTokenHash
import ru.tpu.project.core.domain.uniapi.ApiStudentData
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate
import ru.tpu.project.http.middleware.GatewayIdentity
import ru.tpu.project.http.routes.auth.AuthRoutes
import ru.tpu.project.infra.http.SecurityCookiesProvider

class AuthServiceSpec extends CatsEffectSuite:
  private def expectRight[A](result: Either[AppError, A]): A =
    result.fold(
      error => fail(s"Expected Right but got Left: $error"),
      identity
    )

  given Hasher = new Hasher:
    override def hash(value: String): String = s"hashed-$value"
    override def verify(hash: String, token: String): Boolean =
      hash == s"hashed-$token"

  def mockTokensBuilder: TokensBuilder[IO] = new TokensBuilder[IO]:
    override def buildAccessToken(userId: UserId): IO[SessionAccessToken] =
      IO.pure(SessionAccessToken("mock-access-token"))
    override def decodeAccessToken(accessToken: SessionAccessToken): cats.data.OptionT[IO, UserId] =
      cats.data.OptionT.pure(UserId(1))
    override def buildRefreshToken: SessionRefreshToken =
      SessionRefreshToken("mock-refresh-token")

  def mockTokenEncryptor: TokenEncryptor = new TokenEncryptor:
    override def encrypt(token: OAuthRefreshToken): EncryptedOAuthRefreshToken =
      EncryptedOAuthRefreshToken("encrypted-mock-" + token.value)
    override def decrypt(encrypted: EncryptedOAuthRefreshToken): OAuthRefreshToken =
      OAuthRefreshToken(encrypted.value.replaceFirst("encrypted-mock-", ""))

  def mockOAuthSuccess: UniversityApi[IO] = new UniversityApi[IO]:
    override def login(code: String, codeVerifier: String, redirectUri: Option[String]): EitherT[IO, ClientError, OauthShortTermSession] =
      val now = Instant.now()
      EitherT.pure(OauthShortTermSession(
        OAuthAccessToken("access-token-123"),
        OAuthRefreshToken("refresh-token-456"),
        now,
        now.plusSeconds(3600)
      ))

    override def refresh(session: OauthLongTermSession): EitherT[IO, ClientError, OauthShortTermSession] =
      val now = Instant.now()
      EitherT.pure(OauthShortTermSession(
        OAuthAccessToken("new-access-token"),
        OAuthRefreshToken("new-refresh-token"),
        now,
        now.plusSeconds(3600)
      ))

    override def logout(session: OauthShortTermSession): EitherT[IO, ClientError, Unit] =
      EitherT.pure(())

    override def getUserData(session: OauthShortTermSession): EitherT[IO, ClientError, ApiUserData] =
      EitherT.pure(ApiUserData(
        userId = UserId(1),
        email = Email.unsafe("user@tpu.ru"),
        profilePicture = Some(LimitedString.trust[0, 2047]("https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcQS9h4zxHYUJbMaRIyU_mZrwfEeBaGHuV-Cyw&s")),
        firstName = LimitedString.unsafe[1, 128]("Иван"),
        lastName = LimitedString.unsafe[1, 128]("Иванов"),
        patronym = None
      ))

    override def getStudentData(session: OauthShortTermSession): EitherT[IO, ClientError, Option[ApiStudentData]] =
      EitherT.pure(Some(ApiStudentData(
        course = Course.First,
        school = School.ISHE,
        group = LimitedString.unsafe[0, 63]("1а11")
      )))

  def mockOAuthFailure: UniversityApi[IO] = new UniversityApi[IO]:
    override def login(code: String, codeVerifier: String, redirectUri: Option[String]): EitherT[IO, ClientError, OauthShortTermSession] =
      EitherT.leftT(ClientError.AuthFailed("MOCK_AUTH_FAILED", "Mocked login failure"))
    override def refresh(session: OauthLongTermSession): EitherT[IO, ClientError, OauthShortTermSession] =
      EitherT.leftT(ClientError.AuthFailed("MOCK_AUTH_FAILED", "Mocked refresh failure"))
    override def logout(session: OauthShortTermSession): EitherT[IO, ClientError, Unit] =
      EitherT.pure(())
    override def getUserData(session: OauthShortTermSession): EitherT[IO, ClientError, ApiUserData] =
      EitherT.leftT(ClientError.AuthFailed("MOCK_AUTH_FAILED", "Mocked getUserData failure"))
    override def getStudentData(session: OauthShortTermSession): EitherT[IO, ClientError, Option[ApiStudentData]] =
      EitherT.leftT(ClientError.AuthFailed("MOCK_AUTH_FAILED", "Mocked getStudentData failure"))

  def mockUserRepositorySuccess: UserRepository[IO] = new UserRepository[IO]:
    override def find(userId: UserId): EitherT[IO, RepositoryError, Option[User]] =
      EitherT.pure(None) // Новый пользователь

    override def find(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindUserPayload] =
      EitherT.pure(FindUserPayload(Nil, 0, offset, limit))

    override def createOrUpdate(dto: DtoUserUpdate): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def setCustomProfilePicture(
      userId: UserId,
      profilePicture: Option[LimitedString[0, 2047]]
    ): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def createOrUpdateRole[R <: ru.tpu.project.core.domain.user.roles.Role](role: ru.tpu.project.core.domain.user.roles.Role): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def deleteRole(r: ru.tpu.project.core.domain.user.roles.Role): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(0)

    override def deleteRole(userId: UserId, roleObject: RoleObject): EitherT[IO, RepositoryError, Int] = EitherT.pure(0)

    override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def findCapabilities(u: UserId): EitherT[IO, RepositoryError, Set[UserCapability]] =
      EitherT.pure(Set(UserCapability.CanUpdateProfileDescription))

    override def findMany(ids: List[UserId]): EitherT[IO, RepositoryError, List[ru.tpu.project.core.domain.user.User]] =
      EitherT.pure(List.empty)

    override def findVectors(userIds: List[UserId]): EitherT[IO, RepositoryError, List[(userId: UserId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] =
      EitherT.pure(List.empty)

    override def findOutdatedIds(limit: Int): EitherT[IO, RepositoryError, List[UserId]] =
      EitherT.pure(List.empty)

    override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[IO, RepositoryError, Unit] =
      EitherT.pure(())

  def mockSessionRepositorySuccess: SessionRepository[IO] = new SessionRepository[IO]:
    override def create(session: Session): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def findAndRevoke(hash: SessionRefreshTokenHash, owner: Option[UserId]): EitherT[IO, RepositoryError, Option[Session]] =
      val now = Instant.now()
      val session = Session(
        sessionId = ru.tpu.project.core.domain.session.SessionId.random,
        userId = UserId(1),
        tokenHash = hash,
        issuedAt = now.minusSeconds(100),
        expiresAt = now.plusSeconds(86400),
        isRevoked = false
      )
      EitherT.pure(Some(session).filter(s => owner.forall(_ == s.userId)))

    override def revokeAll(userId: UserId): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(0)

  def mockOauthSessionRepositorySuccess: OauthSessionRepository[IO] = new OauthSessionRepository[IO]:
    override def create(session: OauthLongTermSession): EitherT[IO, RepositoryError, Int] =
      EitherT.pure(1)

    override def findNewestOlderThanAndRevoke(days: Long, now: java.time.Instant): EitherT[IO, RepositoryError, List[(UserId, OauthLongTermSession)]] =
      EitherT.pure(List())

    override def findLastByUserId(userId: UserId): EitherT[IO, RepositoryError, Option[OauthLongTermSession]] =
      EitherT.pure(None)

  private def authService = AuthService.impl(
    mockTokensBuilder,
    mockOAuthSuccess,
    mockUserRepositorySuccess,
    mockSessionRepositorySuccess,
    mockOauthSessionRepositorySuccess,
    mockTokenEncryptor
  )

  private val cookies = SecurityCookiesProvider.developmentImpl
  private val dev = GatewayIdentity.checkCookies(cookies, mockTokensBuilder)(
    AuthRoutes.routes(authService, cookies, mockTokensBuilder, requireGateway = true).orNotFound
  )
  private val loginRequest = Request[IO](Method.POST, uri"/auth/login")
    .withEntity("""{"code":"code","codeVerifier":"verifier"}""")
    .putHeaders(headers.`Content-Type`(MediaType.application.json))

  test("dev login requires one verified TPU identity matching the upstream account"):
    val owner = Header.Raw(ci"X-TPU-User", "1")
    for
      _ <- dev.run(loginRequest).map(r => assertEquals(r.status, Status.Unauthorized))
      _ <- dev.run(loginRequest.putHeaders(owner)).map(r => assertEquals(r.status, Status.Ok))
      _ <- dev.run(loginRequest.putHeaders(Header.Raw(ci"X-TPU-User", "2"))).map(r => assertEquals(r.status, Status.Forbidden))
      _ <- dev.run(loginRequest.putHeaders(Header.Raw(ci"X-TPU-User", "01"))).map(r => assertEquals(r.status, Status.Unauthorized))
      _ <- dev.run(loginRequest.withHeaders(loginRequest.headers ++ Headers(owner, owner))).map(r => assertEquals(r.status, Status.Unauthorized))
    yield ()

  test("local and prod login do not trust or require a proxy identity"):
    val direct = AuthRoutes.routes(authService, cookies, mockTokensBuilder).orNotFound
    for
      _ <- direct.run(loginRequest).map(r => assertEquals(r.status, Status.Ok))
      _ <- direct.run(loginRequest.putHeaders(Header.Raw(ci"X-TPU-User", "2"))).map(r => assertEquals(r.status, Status.Ok))
    yield ()

  test("dev refresh and logout restrict revocation to the gateway user"):
    List(uri"/auth/refresh", uri"/auth/logout").traverse_ { path =>
      val request = Request[IO](Method.POST, path).addCookie("refreshToken", "valid")
      for
        _ <- dev.run(request).map(r => assertEquals(r.status, Status.Unauthorized))
        denied <- dev.run(request.putHeaders(Header.Raw(ci"X-TPU-User", "2")))
        body <- denied.as[String]
        _ = assert(body.contains("SESSION_NOT_FOUND"))
        _ <- dev.run(request.putHeaders(Header.Raw(ci"X-TPU-User", "1"))).map(r => assertEquals(r.status, Status.Ok))
      yield ()
    }

  test("dev rejects mismatched or duplicate session cookies and clears both"):
    val request = Request[IO](Method.GET, uri"/auth/status").putHeaders(Header.Raw(ci"X-TPU-User", "1"))
    val valid = request.addCookie("accessToken", "valid")
    for
      _ <- dev.run(valid).map(r => assertEquals(r.status, Status.Ok))
      _ <- List(
        valid.putHeaders(Header.Raw(ci"X-TPU-User", "2")),
        request.putHeaders(Header.Raw(ci"Cookie", "accessToken=a; accessToken=b")),
        request.putHeaders(Header.Raw(ci"Cookie", "refreshToken=a; refreshToken=b"))
      ).traverse_ { req =>
        dev.run(req).map { response =>
          assertEquals(response.status, Status.Unauthorized)
          assertEquals(response.cookies.map(_.name).toSet, Set("accessToken", "refreshToken"))
          assert(response.cookies.forall(_.maxAge.contains(0L)))
        }
      }
    yield ()

  test("login should succeed with valid credentials"):
    authService.login("auth-code-123", "code-verifier-456", Some("redirect-uri-789"), None).value.map { result =>
      val (accessToken, refreshToken) = expectRight(result)
      assertEquals(accessToken.value, "mock-access-token")
      assertEquals(refreshToken.value, "mock-refresh-token")
    }

  test("login should fail when OAuth returns error"):
    val authService = AuthService.impl(
      mockTokensBuilder,
      mockOAuthFailure,
      mockUserRepositorySuccess,
      mockSessionRepositorySuccess,
      mockOauthSessionRepositorySuccess,
      mockTokenEncryptor
    )

    authService.login("invalid-code", "invalid-verifier", None, None).value.map { result =>
      assert(result.isLeft)
    }

  test("logout should succeed with valid session"):
    val refreshToken = SessionRefreshToken("mock-refresh-token")
    authService.logout(refreshToken, None).value.map { result =>
      assertEquals(result, Right(()))
    }

  test("logout should fail when session not found"):
    val mockSessionRepo = new SessionRepository[IO]:
      override def create(session: Session): EitherT[IO, RepositoryError, Int] =
        EitherT.pure(1)
      override def findAndRevoke(hash: SessionRefreshTokenHash, owner: Option[UserId]): EitherT[IO, RepositoryError, Option[Session]] =
        EitherT.pure(None)
      override def revokeAll(userId: UserId): EitherT[IO, RepositoryError, Int] =
        EitherT.pure(0)

    val authService = AuthService.impl(
      mockTokensBuilder,
      mockOAuthSuccess,
      mockUserRepositorySuccess,
      mockSessionRepo,
      mockOauthSessionRepositorySuccess,
      mockTokenEncryptor
    )

    val refreshToken = SessionRefreshToken("invalid-token")
    authService.logout(refreshToken, None).value.map { result =>
      assert(result.isLeft)
    }

  test("refresh should succeed with valid session"):
    val refreshToken = SessionRefreshToken("mock-refresh-token")
    authService.refresh(refreshToken, None).value.map { result =>
      val (accessToken, newRefreshToken) = expectRight(result)
      assertEquals(accessToken.value, "mock-access-token")
      assertEquals(newRefreshToken.value, "mock-refresh-token")
    }

  test("refresh should fail with expired session"):
    val mockSessionRepo = new SessionRepository[IO]:
      override def create(session: Session): EitherT[IO, RepositoryError, Int] =
        EitherT.pure(1)
      override def findAndRevoke(hash: SessionRefreshTokenHash, owner: Option[UserId]): EitherT[IO, RepositoryError, Option[Session]] =
        val now = Instant.now()
        val expiredSession = Session(
          sessionId = ru.tpu.project.core.domain.session.SessionId.random,
          userId = UserId(1),
          tokenHash = hash,
          issuedAt = now.minusSeconds(100000),
          expiresAt = now.minusSeconds(1000), // истекла
          isRevoked = false
        )
        EitherT.pure(Some(expiredSession))
      override def revokeAll(userId: UserId): EitherT[IO, RepositoryError, Int] =
        EitherT.pure(0)

    val authService = AuthService.impl(
      mockTokensBuilder,
      mockOAuthSuccess,
      mockUserRepositorySuccess,
      mockSessionRepo,
      mockOauthSessionRepositorySuccess,
      mockTokenEncryptor
    )

    val refreshToken = SessionRefreshToken("expired-token")
    authService.refresh(refreshToken, None).value.map { result =>
      assert(result.isLeft)
    }
