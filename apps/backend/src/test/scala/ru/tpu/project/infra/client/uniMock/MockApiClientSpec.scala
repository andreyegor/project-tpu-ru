package ru.tpu.project.infra.client.uniMock

import cats.effect.IO
import cats.syntax.all.*
import munit.CatsEffectSuite

import java.time.Instant

import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.uniapi.ApiStudentData
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School

class MockApiClientSpec extends CatsEffectSuite:
  private val client = MockAPIClient.impl[IO]()

  private def expectRight[A](result: Either[ClientError, A]): A =
    result.fold(
      error => fail(s"Expected Right but got Left: $error"),
      identity
    )

  test("local-student logs in with the student contract data"):
    for
      loginResult <- client.login("local-student", "verifier", None).value
      session = expectRight(loginResult)
      userResult <- client.getUserData(session).value
      studentResult <- client.getStudentData(session).value
    yield
      val userData = expectRight(userResult)
      assertEquals(userData.userId, UserId(2))
      assertEquals(userData.email, Email.unsafe("local-student@local.test"))
      assertEquals(
        expectRight(studentResult),
        Some(ApiStudentData(
          Course.Second,
          School.ISHITR,
          LimitedString.unsafe[0, 63]("ЛТ-401")
        ))
      )

  private case class ExpectedAccount(
    code: String,
    userId: Int,
    email: String,
    firstName: String,
    lastName: String,
    studentData: Option[ApiStudentData]
  )

  private val studentFixture = Some(ApiStudentData(
    Course.Second,
    School.ISHITR,
    LimitedString.unsafe[0, 63]("ЛТ-401")
  ))

  private val expectedAccounts = List(
    ExpectedAccount("local-admin", 1, "local-admin@local.test", "Локальный", "Администратор", None),
    ExpectedAccount(
      "local-student",
      2,
      "local-student@local.test",
      "Локальный",
      "Студент",
      studentFixture
    ),
    ExpectedAccount("local-mentor", 3, "local-mentor@local.test", "Локальный", "Ментор", None),
    ExpectedAccount("local-moderator", 4, "local-moderator@local.test", "Локальный", "Модератор", None),
    ExpectedAccount("local-teacher", 5, "local-teacher@local.test", "Локальный", "Преподаватель", None),
    ExpectedAccount("local-curator", 6, "local-curator@local.test", "Локальный", "Куратор", None),
    ExpectedAccount("local-user", 7, "local-user@local.test", "Локальный", "Пользователь", None),
    ExpectedAccount("local-roop", 8, "local-roop@local.test", "Локальный", "Рооп", None)
  )

  private def expectedUserData(expected: ExpectedAccount): ApiUserData =
    ApiUserData(
      UserId(expected.userId),
      Email.unsafe(expected.email),
      None,
      LimitedString.unsafe[1, 128](expected.firstName),
      LimitedString.unsafe[1, 128](expected.lastName),
      None
    )

  private def loginAccount(expected: ExpectedAccount): IO[ApiUserData] =
    for
      loginResult <- client.login(expected.code, "verifier", None).value
      session = expectRight(loginResult)
      userResult <- client.getUserData(session).value
      studentResult <- client.getStudentData(session).value
    yield
      val userData = expectRight(userResult)
      assertEquals(userData, expectedUserData(expected))
      assertEquals(expectRight(studentResult), expected.studentData)
      userData

  test("all eight local contract codes log in as distinct contract users"):
    expectedAccounts.traverse(loginAccount).map: users =>
      assertEquals(users.map(_.userId.value).distinct.size, 8)

  test("unknown code is rejected without echoing credentials"):
    client.login("local-nosuchcode", "verifier", None).value.map: result =>
      assertEquals(result.left.toOption, Some(ClientError.AuthFailed("AUTH_FAILED", "Unknown local login code")))

  test("profile and student lookup reject unknown, non-canonical and expired access tokens"):
    val now = Instant.now()
    val expired = OauthShortTermSession.create(OAuthAccessToken("local-mock-access-1"), OAuthRefreshToken("test"), Instant.EPOCH)
    val invalid = List("foreign-token", "local-mock-access-01", "local-mock-access-+1").map: token =>
      OauthShortTermSession.create(OAuthAccessToken(token), OAuthRefreshToken("test"), now)
    (expired :: invalid).traverse_ : session =>
      for
        user <- client.getUserData(session).value
        student <- client.getStudentData(session).value
      yield
        val error = Some(ClientError.AuthFailed("AUTH_FAILED", "Invalid local access token"))
        assertEquals(user.left.toOption, error)
        assertEquals(student.left.toOption, error)

  test("refresh keeps the account and rejects unknown, expired and revoked sessions"):
    val session = OauthLongTermSession.create(UserId(2), EncryptedOAuthRefreshToken("test"), Instant.now())
    val invalid = List(
      session.copy(userId = UserId(99)),
      session.copy(expiresAt = Instant.EPOCH),
      session.copy(isRevoked = true)
    )
    for
      result <- client.refresh(session).value
      user <- client.getUserData(expectRight(result)).value
      rejected <- invalid.traverse(value => client.refresh(value).value)
    yield
      assertEquals(expectRight(user).userId, session.userId)
      assert(rejected.forall(_.left.exists(_.code == "AUTH_FAILED")))
