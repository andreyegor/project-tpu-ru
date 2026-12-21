package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stub
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.time.Instant

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.algebra.repository.session.SessionRepository
import ru.tpu.project.core.algebra.repository.user.FindUserPayload
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.uniapi.ApiStudentData
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate

class UpdateUserDataJobSpec extends CatsEffectSuite, Stubs:

  given Logger[IO] = Slf4jLogger.getLogger[IO]

  private def repoOk[A](value: A): EitherT[IO, RepositoryError, A] =
    EitherT.pure[IO, RepositoryError](value)

  private def clientOk[A](value: A): EitherT[IO, ClientError, A] =
    EitherT.pure[IO, ClientError](value)

  private def clientFail[A](error: ClientError): EitherT[IO, ClientError, A] =
    EitherT.leftT[IO, A](error)

  private val tokenEncryptor = new TokenEncryptor:
    override def encrypt(token: OAuthRefreshToken): EncryptedOAuthRefreshToken =
      EncryptedOAuthRefreshToken(token.value)

    override def decrypt(encryptedToken: EncryptedOAuthRefreshToken): OAuthRefreshToken =
      OAuthRefreshToken(encryptedToken.value)

  final private class TrackingUserRepo extends UserRepository[IO]:
    var createOrUpdateCalled = false
    var createOrUpdateRoleCalled = false
    var deleteRoleCalled = false

    override def createOrUpdate(u: DtoUserUpdate): EitherT[IO, RepositoryError, Int] =
      createOrUpdateCalled = true
      repoOk(1)

    override def setCustomProfilePicture(
      userId: UserId,
      profilePicture: Option[LimitedString[0, 2047]]
    ): EitherT[IO, RepositoryError, Int] =
      repoOk(1)

    override def find(u: UserId): EitherT[IO, RepositoryError, Option[ru.tpu.project.core.domain.user.User]] =
      repoOk(None)

    override def find(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindUserPayload] =
      repoOk(FindUserPayload(Nil, 0, offset, limit))

    override def createOrUpdateRole[R <: Role](r: Role): EitherT[IO, RepositoryError, Int] =
      createOrUpdateRoleCalled = true
      repoOk(1)

    override def deleteRole(r: Role): EitherT[IO, RepositoryError, Int] =
      deleteRoleCalled = true
      repoOk(1)

    override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]): EitherT[IO, RepositoryError, Int] =
      repoOk(1)

    override def findCapabilities(u: UserId): EitherT[IO, RepositoryError, Set[UserCapability]] =
      repoOk(Set(UserCapability.CanUpdateProfileDescription))

    override def deleteRole(userId: UserId, roleObject: RoleObject): EitherT[IO, RepositoryError, Int] =
      repoOk(0)

    override def findMany(ids: List[UserId]): EitherT[IO, RepositoryError, List[ru.tpu.project.core.domain.user.User]] =
      repoOk(List.empty)

    override def findVectors(userIds: List[UserId]): EitherT[IO, RepositoryError, List[(userId: UserId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] =
      repoOk(List.empty)

    override def findOutdatedIds(limit: Int): EitherT[IO, RepositoryError, List[UserId]] =
      repoOk(List.empty)

    override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[IO, RepositoryError, Unit] =
      repoOk(())

  final private class Env(now: Instant, userId: UserId):
    val oldSession: OauthLongTermSession = OauthLongTermSession.create(userId, EncryptedOAuthRefreshToken("old"), now)
    val shortTerm: OauthShortTermSession = OauthShortTermSession.create(OAuthAccessToken("a"), OAuthRefreshToken("r"), now)

    val oauthSessionRepo: Stub[OauthSessionRepository[IO]] = stub[OauthSessionRepository[IO]]
    val sessionRepo: Stub[SessionRepository[IO]] = stub[SessionRepository[IO]]
    val uniApi: Stub[UniversityApi[IO]] = stub[UniversityApi[IO]]
    val userRepo = new TrackingUserRepo

    val userData: ApiUserData = ApiUserData(
      userId,
      Email.trust("u@t.ru"),
      Some(LimitedString.trust[0, 2047]("pururu")),
      LimitedString.trust[1, 128]("A"),
      LimitedString.trust[1, 128]("B"),
      None
    )

    val studentData: ApiStudentData = ApiStudentData(
      Course.First,
      School.ISHE,
      LimitedString.trust[0, 63]("G1")
    )

    def program: IO[Unit] =
      UpdateUserDataJob.run[IO](oauthSessionRepo, userRepo, sessionRepo, uniApi, tokenEncryptor)

  test("run should update user and create new long term session"):
    val now = Instant.now()
    val userId = UserId(123)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((userId, env.oldSession))))
    env.oauthSessionRepo.create.returnsWith(repoOk(1))

    env.uniApi.refresh.returnsWith(clientOk(env.shortTerm))
    env.uniApi.getUserData.returnsWith(clientOk(env.userData))
    env.uniApi.getStudentData.returnsWith(clientOk(Some(env.studentData)))

    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assert(env.userRepo.createOrUpdateCalled, "user should be updated")
      assert(env.userRepo.createOrUpdateRoleCalled, "student role should be created")
      assertEquals(env.oauthSessionRepo.create.times, 1)
      assertEquals(env.sessionRepo.revokeAll.times, 0)

  test("run should revoke all sessions if API refresh fails"):
    val now = Instant.now()
    val userId = UserId(999)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((userId, env.oldSession))))

    env.uniApi.refresh.returnsWith(clientFail(ClientError.AuthFailed("UPSTREAM_AUTH_FAILED", "Authentication with the university API failed")))

    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assertEquals(env.sessionRepo.revokeAll.calls, List(userId))
      assertEquals(env.userRepo.createOrUpdateCalled, false)
      assertEquals(env.oauthSessionRepo.create.times, 0)

  test("run should revoke all sessions if getUserData fails"):
    val now = Instant.now()
    val userId = UserId(888)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((userId, env.oldSession))))

    env.uniApi.refresh.returnsWith(clientOk(env.shortTerm))
    env.uniApi.getUserData.returnsWith(clientFail(ClientError.BadRequest("UPSTREAM_BAD_REQUEST", "Invalid request sent to the university API")))

    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assertEquals(env.sessionRepo.revokeAll.calls, List(userId))
      assertEquals(env.userRepo.createOrUpdateCalled, false)
      assertEquals(env.oauthSessionRepo.create.times, 0)

  test("run should revoke all sessions if getStudentData fails"):
    val now = Instant.now()
    val userId = UserId(777)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((userId, env.oldSession))))

    env.uniApi.refresh.returnsWith(clientOk(env.shortTerm))
    env.uniApi.getUserData.returnsWith(clientOk(env.userData))
    env.uniApi.getStudentData.returnsWith(clientFail(ClientError.BadRequest("UPSTREAM_BAD_REQUEST", "Invalid request sent to the university API")))

    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assertEquals(env.sessionRepo.revokeAll.calls, List(userId))
      assertEquals(env.userRepo.createOrUpdateCalled, false)
      assertEquals(env.oauthSessionRepo.create.times, 0)

  test("run should delete student role when no student data is returned"):
    val now = Instant.now()
    val userId = UserId(555)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((userId, env.oldSession))))
    env.oauthSessionRepo.create.returnsWith(repoOk(1))

    env.uniApi.refresh.returnsWith(clientOk(env.shortTerm))
    env.uniApi.getUserData.returnsWith(clientOk(env.userData))
    env.uniApi.getStudentData.returnsWith(clientOk(None))

    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assert(env.userRepo.createOrUpdateCalled, "user should be updated")
      assert(env.userRepo.deleteRoleCalled, "student role should be deleted when no student data is returned")
      assertEquals(env.sessionRepo.revokeAll.times, 0)

  test("run should handle empty session list gracefully"):
    val now = Instant.now()
    val userId = UserId(1)
    val env = new Env(now, userId)

    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List.empty))
    env.sessionRepo.revokeAll.returnsWith(repoOk(1))

    for
      _ <- env.program
    yield
      assertEquals(env.uniApi.refresh.times, 0)
      assertEquals(env.userRepo.createOrUpdateCalled, false)
      assertEquals(env.sessionRepo.revokeAll.times, 0)

  test("a failed repository scan skips the provider without invalidating local sessions"):
    val env = new Env(Instant.now(), UserId(7))
    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(
      EitherT.leftT(RepositoryError.Conflict("BUSY", "temporary conflict"))
    )
    env.program.map: _ =>
      assertEquals(env.uniApi.refresh.times, 0)
      assertEquals(env.oauthSessionRepo.create.times, 0)
      assertEquals(env.sessionRepo.revokeAll.times, 0)
      assert(!env.userRepo.createOrUpdateCalled)

  test("a database error persisting the new OAuth session does not log the user out"):
    val id = UserId(7)
    val env = new Env(Instant.now(), id)
    env.oauthSessionRepo.findNewestOlderThanAndRevoke.returnsWith(repoOk(List((id, env.oldSession))))
    env.uniApi.refresh.returnsWith(clientOk(env.shortTerm))
    env.uniApi.getUserData.returnsWith(clientOk(env.userData))
    env.uniApi.getStudentData.returnsWith(clientOk(Some(env.studentData)))
    env.oauthSessionRepo.create.returnsWith(EitherT.leftT(RepositoryError.Conflict("BUSY", "temporary conflict")))
    env.program.map: _ =>
      assert(env.userRepo.createOrUpdateRoleCalled)
      assertEquals(env.oauthSessionRepo.create.times, 1)
      assertEquals(env.sessionRepo.revokeAll.times, 0)
