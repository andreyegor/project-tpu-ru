package ru.tpu.project.core.service.application

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import ru.tpu.project.core.algebra.repository.application.ApplicationRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.FindUserPayload
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ApplicationDecision
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMessengers
import ru.tpu.project.core.domain.user.UserMeta
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.student.StudentMeta
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate
import ru.tpu.project.core.service.common.CheckCapabilities

class ApplicationServiceSpec extends CatsEffectSuite, Stubs:

  private val mentorId: UserId = UserId(3)
  private val studentId: UserId = UserId(2)
  private val nonStudentId: UserId = UserId(7)
  private val projectId: ProjectId = ProjectId.unsafe("j-9xik6V")
  private val roleId: ProjectRoleId = ProjectRoleId.unsafe("1234567890abcdef")

  private def makeUser(id: UserId, roles: Set[Role]): User =
    User(
      userId = id,
      email = Email.unsafe(s"user${id.value}@local.test"),
      profilePicture = None,
      capabilities = Set.empty,
      roles = roles,
      meta = UserMeta(
        firstName = LimitedString.unsafe[1, 255]("Test"),
        lastName = LimitedString.unsafe[1, 255]("User"),
        patronym = None,
        bio = SafeString.unsafe[0, 511](""),
        skills = List.empty,
        messengers = UserMessengers(None, None, None),
        portfolioLink = None,
        interests = None
      )
    )

  private def studentRole(id: UserId, course: Course): Student =
    Student(
      userId = id,
      course = course,
      school = School.ISHITR,
      meta = StudentMeta(group = LimitedString.unsafe[0, 63]("8K41"))
    )

  private def userRepoWith(users: Map[UserId, User]): UserRepository[IO] =
    new UserRepository[IO]:
      override def find(u: UserId): EitherT[IO, RepositoryError, Option[User]] =
        EitherT.pure(users.get(u))
      override def find(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindUserPayload] = ???
      override def createOrUpdate(u: DtoUserUpdate): EitherT[IO, RepositoryError, Int] = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]): EitherT[IO, RepositoryError, Int] = ???
      override def createOrUpdateRole[R <: Role](r: Role): EitherT[IO, RepositoryError, Int] = ???
      override def deleteRole(r: Role): EitherT[IO, RepositoryError, Int] = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]): EitherT[IO, RepositoryError, Int] = ???
      override def findCapabilities(u: UserId): EitherT[IO, RepositoryError, Set[UserCapability]] = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject): EitherT[IO, RepositoryError, Int] = ???
      override def findMany(ids: List[UserId]): EitherT[IO, RepositoryError, List[User]] = ???
      override def findVectors(userIds: List[UserId]): EitherT[IO, RepositoryError, List[(userId: UserId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] = ???
      override def findOutdatedIds(limit: Int): EitherT[IO, RepositoryError, List[UserId]] = ???
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[IO, RepositoryError, Unit] = ???

  private def checkCaps(capsByUser: Map[UserId, Set[UserCapability]]): CheckCapabilities[IO] =
    new CheckCapabilities[IO]:
      override def find(u: UserId): EitherT[IO, AppError, Set[UserCapability]] =
        EitherT.pure(capsByUser.getOrElse(u, Set.empty))
      override def isSubset(u: UserId, caps: Set[UserCapability]): EitherT[IO, AppError, Boolean] =
        find(u).map(caps.subsetOf)
      override def subsetOrError(u: UserId, caps: Set[UserCapability]): EitherT[IO, AppError, Unit] =
        isSubset(u, caps).flatMap(ok =>
          EitherT.cond[IO](
            ok,
            (),
            AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "Insufficient permissions"): AppError
          )
        )

  test("Invitation succeeds when mentor without Student role invites eligible student"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    var created: Option[ProjectRoleApplication] = None
    appRepo.createInvitation.returns: app =>
      created = Some(app)
      EitherT.pure(())
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )
    projectRepo.hasFreeSpots.returnsWith(EitherT.pure(true))

    val userRepo = userRepoWith(
      Map(
        mentorId -> makeUser(mentorId, Set(Mentor(mentorId))),
        studentId -> makeUser(studentId, Set(studentRole(studentId, Course.Second)))
      )
    )

    val service = ApplicationService.impl[IO](
      appRepo,
      projectRepo,
      userRepo,
      checkCaps(Map(mentorId -> Set(UserCapability.CanManageOwnProjectsApplications)))
    )

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Invitation, Some(studentId))
    service.createApplication(mentorId, req).value.map: result =>
      assert(result.isRight, s"Expected Right, got $result")
      assertEquals(created.map(_.studentID), Some(studentId))
      assertEquals(created.map(_.applicationType), Some(ProjectRoleApplicationType.Invitation))

  test("Invitation fails with NOT_A_STUDENT when target user lacks Student role"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )

    val userRepo = userRepoWith(
      Map(
        mentorId -> makeUser(mentorId, Set(Mentor(mentorId), studentRole(mentorId, Course.Second))),
        nonStudentId -> makeUser(nonStudentId, Set(Mentor(nonStudentId)))
      )
    )

    val service = ApplicationService.impl[IO](
      appRepo,
      projectRepo,
      userRepo,
      checkCaps(Map(mentorId -> Set(UserCapability.CanManageOwnProjectsApplications)))
    )

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Invitation, Some(nonStudentId))
    service.createApplication(mentorId, req).value.map:
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "NOT_A_STUDENT")
      case other => fail(s"Expected NOT_A_STUDENT, got $other")

  test("Invitation fails with WRONG_COURSE when target student course does not match project type"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Real))
    )

    val userRepo = userRepoWith(
      Map(
        mentorId -> makeUser(mentorId, Set(Mentor(mentorId), studentRole(mentorId, Course.Fourth))),
        studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))
      )
    )

    val service = ApplicationService.impl[IO](
      appRepo,
      projectRepo,
      userRepo,
      checkCaps(Map(mentorId -> Set(UserCapability.CanManageOwnProjectsApplications)))
    )

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Invitation, Some(studentId))
    service.createApplication(mentorId, req).value.map:
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "WRONG_COURSE")
      case other => fail(s"Expected WRONG_COURSE, got $other")

  test("Application still validates caller student profile and course"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Real))
    )

    val userRepo = userRepoWith(
      Map(
        studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))
      )
    )

    val service = ApplicationService.impl[IO](
      appRepo,
      projectRepo,
      userRepo,
      checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles)))
    )

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map:
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "WRONG_COURSE")
      case other => fail(s"Expected WRONG_COURSE, got $other")

  test("Repeated submission returns the existing ID even at both limits"):
    val existing = ProjectRoleApplicationId.random
    val pending = List((roleId, projectId, existing), (ProjectRoleId.random, projectId, ProjectRoleApplicationId.random)) ++
      List.fill(3)((ProjectRoleId.random, ProjectId.random, ProjectRoleApplicationId.random))
    assertEquals(ApplicationDecision.evaluate(roleId, projectId, pending), ApplicationDecision.Existing(existing))
    assertEquals(ApplicationDecision.evaluate(ProjectRoleId.random, ProjectId.random, pending), ApplicationDecision.GlobalLimit)

  test("Two pending roles per project, cancellation frees a slot"):
    val pending = List.fill(2)((ProjectRoleId.random, projectId, ProjectRoleApplicationId.random))
    assertEquals(ApplicationDecision.evaluate(roleId, projectId, pending), ApplicationDecision.ProjectLimit)
    assertEquals(ApplicationDecision.evaluate(roleId, ProjectId.random, pending), ApplicationDecision.Insert)
    assertEquals(ApplicationDecision.evaluate(roleId, projectId, pending.tail), ApplicationDecision.Insert)

  test("Service returns the stored application ID on retry"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]
    val existing = ProjectRoleApplicationId.random
    appRepo.submit.returnsWith(EitherT.pure(ApplicationDecision.Existing(existing)))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )
    projectRepo.hasFreeSpots.returnsWith(EitherT.pure(true))
    val service = ApplicationService.impl[IO](
      appRepo,
      projectRepo,
      userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First))))),
      checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles)))
    )
    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map: result =>
      assertEquals(result, Right(CreateApplicationResponse(existing)))
