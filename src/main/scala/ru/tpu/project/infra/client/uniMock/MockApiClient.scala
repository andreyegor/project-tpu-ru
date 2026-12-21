package ru.tpu.project.infra.client.uniMock

import cats.Monad
import cats.data.EitherT
import cats.effect.Clock

import java.time.Instant

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.uniapi.*
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.student.*

object MockAPIClient:
  final private case class LocalAccount(
    code: String,
    userId: UserId,
    email: String,
    firstName: String,
    lastName: String
  ):
    val accessToken: OAuthAccessToken = OAuthAccessToken(s"local-mock-access-${userId.value}")

    def newSession(now: Instant): OauthShortTermSession =
      OauthShortTermSession.create(accessToken, OAuthRefreshToken(s"local-mock-refresh-${userId.value}"), now)

  private val accounts: List[LocalAccount] = List(
    LocalAccount("local-admin", UserId(1), "local-admin@local.test", "Локальный", "Администратор"),
    LocalAccount("local-student", UserId(2), "local-student@local.test", "Локальный", "Студент"),
    LocalAccount("local-mentor", UserId(3), "local-mentor@local.test", "Локальный", "Ментор"),
    LocalAccount("local-moderator", UserId(4), "local-moderator@local.test", "Локальный", "Модератор"),
    LocalAccount("local-teacher", UserId(5), "local-teacher@local.test", "Локальный", "Преподаватель"),
    LocalAccount("local-curator", UserId(6), "local-curator@local.test", "Локальный", "Куратор"),
    LocalAccount("local-user", UserId(7), "local-user@local.test", "Локальный", "Пользователь"),
    LocalAccount("local-roop", UserId(8), "local-roop@local.test", "Локальный", "Рооп")
  )

  private val accountsByCode: Map[String, LocalAccount] =
    accounts.map(account => account.code -> account).toMap

  private val accountsByToken: Map[OAuthAccessToken, LocalAccount] =
    accounts.map(account => account.accessToken -> account).toMap

  private val student: LocalAccount = accountsByCode("local-student")

  private def userDataFor(account: LocalAccount): ApiUserData =
    ApiUserData(
      account.userId,
      Email.unsafe(account.email),
      None,
      LimitedString.unsafe[1, 128](account.firstName),
      LimitedString.unsafe[1, 128](account.lastName),
      None
    )

  private def studentDataFor(userId: UserId): Option[ApiStudentData] =
    if userId.value == student.userId.value then
      Some(
        ApiStudentData(
          Course.Second,
          School.ISHITR,
          LimitedString.unsafe[0, 63]("ЛТ-401")
        )
      )
    else None

  def impl[F[_]: Clock: Monad](): UniversityApi[F] = new UniversityApi[F]:
    private def accountFor(session: OauthShortTermSession): EitherT[F, ClientError, LocalAccount] =
      for
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        account <- EitherT.fromOption[F](
          accountsByToken.get(session.accessToken).filter(_ => session.isValid(now)),
          ClientError.AuthFailed("AUTH_FAILED", "Invalid local access token"): ClientError
        )
      yield account

    override def login(
      code: String,
      codeVerifier: String,
      redirectUri: Option[String]
    ): EitherT[F, ClientError, OauthShortTermSession] =
      for
        account <- EitherT.fromOption(
          accountsByCode.get(code),
          ClientError.AuthFailed("AUTH_FAILED", "Unknown local login code")
        )
        now <- EitherT.liftF(Clock[F].realTimeInstant)
      yield account.newSession(now)

    override def refresh(
      session: OauthLongTermSession
    ): EitherT[F, ClientError, OauthShortTermSession] =
      for
        now <- EitherT.liftF(Clock[F].realTimeInstant)
        account <- EitherT.fromOption[F](
          accounts.find(_.userId == session.userId).filter(_ => session.isValid(now)),
          ClientError.AuthFailed("AUTH_FAILED", "Invalid local refresh session"): ClientError
        )
      yield account.newSession(now)

    override def logout(session: OauthShortTermSession): EitherT[F, ClientError, Unit] =
      EitherT.rightT[F, ClientError](())

    override def getUserData(
      session: OauthShortTermSession
    ): EitherT[F, ClientError, ApiUserData] =
      accountFor(session).map(userDataFor)

    override def getStudentData(
      session: OauthShortTermSession
    ): EitherT[F, ClientError, Option[ApiStudentData]] =
      accountFor(session).map(account => studentDataFor(account.userId))
