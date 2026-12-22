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
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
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
    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(false))
    appRepo.create.returns: app =>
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

    appRepo.countPendingApplications.returnsWith(EitherT.pure(0))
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

  test("Application fails with APPLICATION_ALREADY_EXISTS when pending application for same role exists"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(true))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )

    val userRepo = userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))))
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map:
      case Left(RepositoryError.Conflict(code, _)) => assertEquals(code, "APPLICATION_ALREADY_EXISTS")
      case other => fail(s"Expected APPLICATION_ALREADY_EXISTS, got $other")

  test("Concurrent DB conflict on application create maps to APPLICATION_ALREADY_EXISTS"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(false))
    appRepo.countPendingApplications.returnsWith(EitherT.pure(0))
    appRepo.countPendingApplicationsInProject.returnsWith(EitherT.pure(0))
    appRepo.create.returnsWith(EitherT.leftT(RepositoryError.Conflict("CONFLICT", "Unique constraint violated")))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )
    projectRepo.hasFreeSpots.returnsWith(EitherT.pure(true))

    val userRepo = userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))))
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map:
      case Left(RepositoryError.Conflict(code, _)) => assertEquals(code, "APPLICATION_ALREADY_EXISTS")
      case other => fail(s"Expected APPLICATION_ALREADY_EXISTS, got $other")

  test("Second role in same project succeeds, third fails with TOO_MANY_PROJECT_APPLICATIONS"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(false))
    appRepo.countPendingApplications.returnsWith(EitherT.pure(1))
    appRepo.countPendingApplicationsInProject.returnsWith(EitherT.pure(1))
    appRepo.create.returnsWith(EitherT.pure(()))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )
    projectRepo.hasFreeSpots.returnsWith(EitherT.pure(true))

    val userRepo = userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))))
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    for
      second <- service.createApplication(studentId, req).value
      _ = assert(second.isRight, s"Expected 2nd role in project to succeed, got $second")
      _ = appRepo.countPendingApplicationsInProject.returnsWith(EitherT.pure(2))
      third <- service.createApplication(studentId, req).value
    yield
      third match
        case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "TOO_MANY_PROJECT_APPLICATIONS")
        case other => fail(s"Expected TOO_MANY_PROJECT_APPLICATIONS, got $other")

  test("Sixth global application fails with TOO_MANY_ACTIVE_APPLICATIONS"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(false))
    appRepo.countPendingApplications.returnsWith(EitherT.pure(5))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )

    val userRepo = userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))))
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map:
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "TOO_MANY_ACTIVE_APPLICATIONS")
      case other => fail(s"Expected TOO_MANY_ACTIVE_APPLICATIONS, got $other")

  test("Duplicate pending invitation fails with INVITATION_ALREADY_EXISTS"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(true))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )

    val userRepo = userRepoWith(
      Map(
        mentorId -> makeUser(mentorId, Set(Mentor(mentorId))),
        studentId -> makeUser(studentId, Set(studentRole(studentId, Course.Second)))
      )
    )
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(mentorId -> Set(UserCapability.CanManageOwnProjectsApplications))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Invitation, Some(studentId))
    service.createApplication(mentorId, req).value.map:
      case Left(RepositoryError.Conflict(code, _)) => assertEquals(code, "INVITATION_ALREADY_EXISTS")
      case other => fail(s"Expected INVITATION_ALREADY_EXISTS, got $other")

  test("Re-applying succeeds when no pending application exists for the role"):
    val appRepo = stub[ApplicationRepository[IO]]
    val projectRepo = stub[ProjectRepository[IO]]

    appRepo.hasPendingApplicationForRole.returnsWith(EitherT.pure(false))
    appRepo.countPendingApplications.returnsWith(EitherT.pure(0))
    appRepo.countPendingApplicationsInProject.returnsWith(EitherT.pure(0))
    appRepo.create.returnsWith(EitherT.pure(()))
    projectRepo.getProjectOwnerStatusByRoleId.returnsWith(
      EitherT.pure((ownerId = mentorId, projectId = projectId, status = ProjectStatus.Recruiting, projectType = ProjectType.Study))
    )
    projectRepo.hasFreeSpots.returnsWith(EitherT.pure(true))

    val userRepo = userRepoWith(Map(studentId -> makeUser(studentId, Set(studentRole(studentId, Course.First)))))
    val service = ApplicationService.impl[IO](appRepo, projectRepo, userRepo, checkCaps(Map(studentId -> Set(UserCapability.CanApplyOnProjectRoles))))

    val req = CreateApplicationRequest(roleId, ProjectRoleApplicationType.Application, None)
    service.createApplication(studentId, req).value.map: result =>
      assert(result.isRight, s"Expected re-apply to succeed, got $result")
