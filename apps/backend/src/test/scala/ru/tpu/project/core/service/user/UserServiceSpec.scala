package ru.tpu.project.core.service.user

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite

import ru.tpu.project.core.algebra.repository.user.FindUserPayload
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.SkillId
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMessengers
import ru.tpu.project.core.domain.user.UserMeta
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.curator.Curator
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.student.StudentMeta
import ru.tpu.project.core.domain.user.roles.teacher.Teacher
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate
import ru.tpu.project.core.domain.user.usecase.dto.UserRoleTypeSkillIds
import ru.tpu.project.core.service.common.CheckCapabilities

class UserServiceSpec extends CatsEffectSuite:

  private val mockUserId: UserId = UserId(1)
  private val mockAdminId: UserId = UserId(99)

  private val mockUser: User = User(
    userId = mockUserId,
    email = Email.unsafe("student@tpu.ru"),
    profilePicture = Option(LimitedString.unsafe[0, 2047]("https://example.com/pic11.jpg")),
    capabilities = Set.empty,
    roles = Set.empty[Role],
    meta = UserMeta(
      firstName = LimitedString.unsafe[1, 255]("Иван"),
      lastName = LimitedString.unsafe[1, 255]("Иванов"),
      bio = SafeString.unsafe[0, 511]("БИО"),
      skills = List.empty,
      messengers = UserMessengers.empty,
      portfolioLink = None
    )
  )

  private val mockStudent: Student = Student(
    userId = mockUserId,
    course = Course.First,
    school = School.ISHE,
    meta = StudentMeta(LimitedString.unsafe[0, 63]("8В11"))
  )

  private val mockAdminUser: User = mockUser.copy(
    userId = mockAdminId,
    capabilities = Set(UserCapability.CanManageRoles)
  )

  private val adminWithoutRights: User = mockUser.copy(
    userId = mockAdminId,
    capabilities = Set.empty
  )

  private def repoOk[A](value: A): EitherT[IO, RepositoryError, A] =
    EitherT.pure[IO, RepositoryError](value)

  private def expectRight[A](result: Either[AppError, A]): A =
    result.fold(
      error => fail(s"Expected Right but got Left: $error"),
      identity
    )

  private def assertInvalidCode(result: Either[AppError, ?], expectedCode: String): Unit =
    result match
      case Left(err) => assertEquals(err.code, expectedCode)
      case Right(_) => fail(s"Expected error with code $expectedCode but got Right")

  final private class Env:
    final class FakeUserRepo extends UserRepository[IO]:
      var findByIdResult: UserId => EitherT[IO, RepositoryError, Option[User]] = _ => repoOk(None)
      var findByQueryResult: (String, Int, Int) => EitherT[IO, RepositoryError, FindUserPayload] = (_, offset, limit) => repoOk(FindUserPayload(Nil, 0, offset, limit))
      var createOrUpdateCalls: List[DtoUserUpdate] = Nil
      var createOrUpdateResult: EitherT[IO, RepositoryError, Int] = repoOk(1)
      var createOrUpdateRoleResult: EitherT[IO, RepositoryError, Int] = repoOk(1)
      var deleteRoleResult: EitherT[IO, RepositoryError, Int] = repoOk(1)
      var deleteRoleByObjectResult: EitherT[IO, RepositoryError, Int] = repoOk(0)
      var updateExcludedCapabilitiesResult: EitherT[IO, RepositoryError, Int] = repoOk(1)
      var findCapabilitiesResult: EitherT[IO, RepositoryError, Set[UserCapability]] = repoOk(Set(UserCapability.CanUpdateProfileDescription, UserCapability.CanManageRoles))

      override def find(userId: UserId): EitherT[IO, RepositoryError, Option[User]] =
        findByIdResult(userId)

      override def find(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindUserPayload] =
        findByQueryResult(query, offset, limit)

      override def createOrUpdate(dto: DtoUserUpdate): EitherT[IO, RepositoryError, Int] =
        createOrUpdateCalls = dto :: createOrUpdateCalls
        createOrUpdateResult

      var setCustomProfilePictureCalls: List[(UserId, Option[LimitedString[0, 2047]])] = Nil
      var setCustomProfilePictureResult: EitherT[IO, RepositoryError, Int] = repoOk(1)

      override def setCustomProfilePicture(
        userId: UserId,
        profilePicture: Option[LimitedString[0, 2047]]
      ): EitherT[IO, RepositoryError, Int] =
        setCustomProfilePictureCalls = (userId, profilePicture) :: setCustomProfilePictureCalls
        setCustomProfilePictureResult

      override def createOrUpdateRole[R <: Role](role: Role): EitherT[IO, RepositoryError, Int] =
        createOrUpdateRoleResult

      override def deleteRole(r: Role): EitherT[IO, RepositoryError, Int] =
        deleteRoleResult

      override def deleteRole(userId: UserId, roleObject: RoleObject): EitherT[IO, RepositoryError, Int] =
        deleteRoleByObjectResult

      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]): EitherT[IO, RepositoryError, Int] =
        updateExcludedCapabilitiesResult

      override def findCapabilities(u: UserId): EitherT[IO, RepositoryError, Set[UserCapability]] =
        findCapabilitiesResult

      override def findMany(ids: List[UserId]): EitherT[IO, RepositoryError, List[User]] =
        repoOk(List.empty)

      override def findVectors(userIds: List[UserId]): EitherT[IO, RepositoryError, List[(userId: UserId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] =
        repoOk(List.empty)

      override def findOutdatedIds(limit: Int): EitherT[IO, RepositoryError, List[UserId]] =
        repoOk(List.empty)

      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[IO, RepositoryError, Unit] =
        repoOk(())

    val userRepo = new FakeUserRepo
    val checkCapabilities: CheckCapabilities[IO] = CheckCapabilities.impl[IO](userRepo)
    val service: UserService[IO] = UserService.impl[IO](userRepo, checkCapabilities)

  test("getUserProfile should return full data for Student"):
    val env = new Env
    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser.copy(roles = Set(mockStudent))))

    env.service.getUserProfile(mockUserId).value.map { result =>
      val response = expectRight(result)
      assertEquals(response.userId, mockUserId)
      assert(response.roles.nonEmpty)
      assert(response.roles.keys.exists(_.toLowerCase.contains("student")))
    }

  test("getUserProfile should return data without student info for Default user"):
    val env = new Env
    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser))

    env.service.getUserProfile(mockUserId).value.map { result =>
      val response = expectRight(result)
      assertEquals(response.userId, mockUserId)
      assert(response.roles.keys.forall(!_.toLowerCase.contains("student")))
    }

  test("getUserProfile should fail with NotFound when user doesn't exist"):
    val env = new Env
    env.userRepo.findByIdResult = _ => repoOk(None)

    env.service.getUserProfile(mockUserId).value.map { result =>
      assert(result.left.exists(_.isInstanceOf[RepositoryError.NotFound]))
    }

  test("findUsersCards should map repository users to cards"):
    val env = new Env
    env.userRepo.findByQueryResult = (_, offset, limit) => repoOk(FindUserPayload(List(mockUser), 1, offset, limit))

    env.service.findUsersCards(Some("Иван"), 0, 10).value.map { result =>
      val cards = expectRight(result)
      assertEquals(cards.users.size, 1)
      assertEquals(cards.users.head.userId, mockUserId)
      assertEquals(cards.users.head.meta.firstName, mockUser.meta.firstName)
      assertEquals(cards.users.head.meta.lastName, mockUser.meta.lastName)
    }

  test("updateProfileMeta should update ONLY provided fields and keep old ones (PATCH semantics)"):
    val env = new Env
    val newBio = SafeString.unsafe[0, 512]("Новая биография тестового пользователя! 12345")
    val updateReq = UpdateProfileMetaRequest(bio = Some(newBio), skills = None)

    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser))

    env.service.updateProfileMeta(mockUserId, updateReq).value.map { result =>
      assert(result.isRight)

      val savedMeta = env.userRepo.createOrUpdateCalls.headOption
        .flatMap(_.meta)
        .getOrElse(fail("Expected update payload to be sent to repository"))

      assertEquals(savedMeta.bio, Some(newBio))
      assertEquals(savedMeta.skillIds, None)
    }

  test("updateProfileMeta should update ALL fields if provided"):
    val env = new Env
    val newBio = SafeString.unsafe[0, 512]("Новое био")
    val newPortfolioLink = Link.unsafe("https://github.com/testuser")
    val newSkillIds = List(
      UserRoleTypeSkillIds(
        roleTypeId = ProjectRoleTypeId.unsafe("abc123def456789a"),
        skillIds = List(SkillId.unsafe("abc123def456789a"), SkillId.unsafe("xyz098zyx654321b"))
      )
    )

    val updateReq = UpdateProfileMetaRequest(
      bio = Some(newBio),
      skills = Some(newSkillIds),
      portfolioLink = Some(Some(newPortfolioLink))
    )

    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser))

    env.service.updateProfileMeta(mockUserId, updateReq).value.map { result =>
      assert(result.isRight)

      val savedMeta = env.userRepo.createOrUpdateCalls.headOption
        .flatMap(_.meta)
        .getOrElse(fail("Expected update payload to be sent to repository"))

      assertEquals(savedMeta.bio, Some(newBio))
      assertEquals(savedMeta.skillIds, Some(newSkillIds))
      assertEquals(savedMeta.portfolioLink, Some(Some(newPortfolioLink)))
    }

  test("updateProfileMeta should fail with NotFound if user doesn't exist"):
    val env = new Env
    val updateReq = UpdateProfileMetaRequest(bio = Some(SafeString.unsafe[0, 512]("Неважно")))

    env.userRepo.findByIdResult = _ => repoOk(None)

    env.service.updateProfileMeta(mockUserId, updateReq).value.map { result =>
      assert(result.left.exists(_.isInstanceOf[RepositoryError.NotFound]))
    }

  test("updateProfileMeta should fail with INSUFFICIENT_PERMISSIONS if user lacks capability"):
    val env = new Env
    val updateReq = UpdateProfileMetaRequest(bio = Some(SafeString.unsafe[0, 512]("Hack")))

    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser))
    env.userRepo.findCapabilitiesResult = repoOk(Set.empty)

    env.service.updateProfileMeta(mockUserId, updateReq).value.map { result =>
      assertInvalidCode(result, "INSUFFICIENT_PERMISSIONS")
    }

  test("assignRole should successfully assign role if admin has CanManageRoles"):
    val env = new Env

    env.userRepo.findByIdResult = { userId =>
      userId match
        case `mockAdminId` => repoOk(Some(mockAdminUser))
        case `mockUserId` => repoOk(Some(mockUser))
        case _ => repoOk(None)
    }

    env.service.assignRole(mockAdminId, Teacher(mockUserId)).value.map { result =>
      assert(result.isRight)
    }

  test("assignRole should fail with INSUFFICIENT_PERMISSIONS if admin lacks CanManageRoles"):
    val env = new Env

    env.userRepo.findCapabilitiesResult = repoOk(Set(UserCapability.CanUpdateProfileDescription))
    env.userRepo.findByIdResult = { userId =>
      userId match
        case `mockAdminId` => repoOk(Some(adminWithoutRights))
        case `mockUserId` => repoOk(Some(mockUser))
        case _ => repoOk(None)
    }

    env.service.assignRole(mockAdminId, Teacher(mockUserId)).value.map { result =>
      assertInvalidCode(result, "INSUFFICIENT_PERMISSIONS")
    }

  test("assignRole should fail with AUTO_MANAGED if trying to assign student manually"):
    val env = new Env

    env.service.assignRole(mockAdminId, mockStudent).value.map { result =>
      assertInvalidCode(result, "AUTO_MANAGED")
    }

  test("revokeRole should successfully revoke role from another user"):
    val env = new Env

    env.userRepo.findByIdResult = { userId =>
      userId match
        case `mockAdminId` => repoOk(Some(mockAdminUser))
        case `mockUserId` => repoOk(Some(mockUser))
        case _ => repoOk(None)
    }

    env.service.revokeRole(mockAdminId, mockUserId, Teacher).value.map { result =>
      assert(result.isRight)
    }

  test("revokeRole should fail with ADMIN_SUICIDE if admin tries to revoke their own admin role"):
    val env = new Env

    env.userRepo.findByIdResult = { userId =>
      userId match
        case `mockAdminId` => repoOk(Some(mockAdminUser))
        case _ => repoOk(None)
    }

    env.service.revokeRole(mockAdminId, mockAdminId, Admin).value.map { result =>
      assertInvalidCode(result, "ADMIN_SUICIDE")
    }

  test("revokeRole should allow admin to revoke own non-admin roles"):
    val env = new Env

    env.userRepo.findByIdResult = { userId =>
      userId match
        case `mockAdminId` => repoOk(Some(mockAdminUser))
        case _ => repoOk(None)
    }

    env.service.revokeRole(mockAdminId, mockAdminId, Curator).value.map { result =>
      assert(result.isRight)
    }

  test("UpdateProfileMetaRequest tri-state JSON decoding distinguishes omitted, null, and string"):
    import io.circe.parser.decode

    val omitted = decode[UpdateProfileMetaRequest]("{}")
    assertEquals(omitted, Right(UpdateProfileMetaRequest()))

    val clearPortfolio = decode[UpdateProfileMetaRequest]("""{"portfolioLink": null}""")
    assertEquals(clearPortfolio.map(_.portfolioLink), Right(Some(None)))
    assertEquals(clearPortfolio.map(_.messengers), Right(None))

    val clearTelegram = decode[UpdateProfileMetaRequest]("""{"messengers": {"telegram": null}}""")
    assertEquals(
      clearTelegram.map(_.messengers),
      Right(Some(UpdateUserMessengers(telegram = Some(None), vk = None, element = None)))
    )
    assertEquals(clearTelegram.map(_.portfolioLink), Right(None))

    val setTelegram = decode[UpdateProfileMetaRequest]("""{"messengers": {"telegram": "@valid_user"}}""")
    assertEquals(
      setTelegram.map(_.messengers.flatMap(_.telegram).flatten.map(_.value)),
      Right(Some("@valid_user"))
    )

    val emptyTelegram = decode[UpdateProfileMetaRequest]("""{"messengers": {"telegram": ""}}""")
    assert(emptyTelegram.isLeft, s"Expected decoding failure for empty telegram string, got $emptyTelegram")

  test("updateProfileMeta propagates explicit null clearing and rejects element clearing"):
    val env = new Env
    env.userRepo.findByIdResult = _ => repoOk(Some(mockUser))

    val clearReq = UpdateProfileMetaRequest(
      messengers = Some(UpdateUserMessengers(telegram = Some(None))),
      portfolioLink = Some(None)
    )
    val elementClearReq = UpdateProfileMetaRequest(
      messengers = Some(UpdateUserMessengers(element = Some(None)))
    )

    for
      ok <- env.service.updateProfileMeta(mockUserId, clearReq).value
      _ = assert(ok.isRight)
      savedMeta = env.userRepo.createOrUpdateCalls.headOption.flatMap(_.meta).get
      _ = assertEquals(savedMeta.messengers.flatMap(_.telegram), Some(None))
      _ = assertEquals(savedMeta.messengers.flatMap(_.vk), None)
      _ = assertEquals(savedMeta.portfolioLink, Some(None))
      rejected <- env.service.updateProfileMeta(mockUserId, elementClearReq).value
    yield assertInvalidCode(rejected, "ELEMENT_READONLY")
