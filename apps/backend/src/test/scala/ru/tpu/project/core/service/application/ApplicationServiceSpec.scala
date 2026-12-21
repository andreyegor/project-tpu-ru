package ru.tpu.project.core.service.application

import cats.effect.IO
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import java.time.Instant

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.repository.application.*
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.role.application.*
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus.*
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType.*
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.service.common.CheckCapabilities

class ApplicationServiceSpec extends CatsEffectSuite, Stubs:
  private val applicationId = ProjectRoleApplicationId.random
  private val applyRequest = CreateApplicationRequest(roleId, Application, None)
  private val inviteRequest = CreateApplicationRequest(roleId, Invitation, Some(studentId))
  private val studentMentor = user(ownerId, Mentor(ownerId), studentRole(ownerId, Course.Second))

  private class Fixture(
    val caller: User,
    kind: ProjectRoleApplicationType = Application,
    status: ProjectRoleApplicationStatus = Pending,
    projectType: ProjectType = ProjectType.Study,
    projectStatus: ProjectStatus = ProjectStatus.Recruiting,
    free: Boolean = true,
    pending: Int = 0
  ):
    val applications = stub[ApplicationRepository[IO]]
    val projects = stub[ProjectRepository[IO]]
    val users = stub[UserRepository[IO]]
    val record = ProjectRoleApplication(applicationId, studentId, roleId, projectId, Instant.EPOCH, status, kind)
    val service = ApplicationService.impl(applications, projects, users, CheckCapabilities.impl(users))

    users.findCapabilities.returnsWith(ok(caller.capabilities))
    (users.find(_: UserId)).returnsWith(ok(Some(caller)))
    projects.getProjectOwnerStatusByRoleId.returnsWith(ok((ownerId = ownerId, projectId = projectId, status = projectStatus, projectType = projectType)))
    projects.hasFreeSpots.returnsWith(ok(free))
    applications.countPendingApplications.returnsWith(ok(pending))
    applications.create.returnsWith(ok(()))
    applications.findById.returnsWith(ok(Some(record)))
    applications.updateStatus.returnsWith(ok(()))
    applications.closePendingForRole.returnsWith(ok(()))
    applications.isAcceptedInOtherProject.returnsWith(ok(false))
    applications.approve.returnsWith(ok((approved = true, hasFreeSpots = true)))

    def create(req: CreateApplicationRequest) = service.createApplication(caller.userId, req).value
    def transition(target: ProjectRoleApplicationStatus) =
      service.updateApplicationStatus(caller.userId, applicationId, target).value

    def assertNoChanges(): Unit =
      assertEquals(applications.create.times, 0)
      assertEquals(applications.approve.times, 0)
      assertEquals(applications.updateStatus.times, 0)
      assertEquals(applications.closePendingForRole.times, 0)

  List(
    ProjectType.Study -> Set(Course.First, Course.Second),
    ProjectType.Real -> Set(Course.Third, Course.Fourth),
    ProjectType.Case -> Set(Course.First, Course.Second, Course.Third, Course.Fourth)
  ).foreach: (kind, allowed) =>
    Course.values.foreach: course =>
      test(s"$course applying for $kind must satisfy its course policy"):
        val f = new Fixture(user(studentId, studentRole(studentId, course)), projectType = kind, pending = 4)
        f.create(applyRequest.copy(studentId = Some(otherId))).map: result =>
          if allowed.contains(course) then
            val response = result.fold(throw _, identity)
            assertEquals(f.applications.create.times, 1)
            val added = f.applications.create.calls.head
            assertEquals(added, f.record.copy(applicationID = response.applicationId, createdAt = added.createdAt))
            assertEquals(f.applications.countPendingApplications.calls, List(studentId))
            assertEquals(f.projects.hasFreeSpots.calls, List(roleId))
          else
            assertEquals(result.left.map(_.code), Left("WRONG_COURSE"))
            f.assertNoChanges()

  List(
    ("TOO_MANY_ACTIVE_APPLICATIONS", () => new Fixture(student, pending = 5)),
    ("PROJECT_NOT_ACCEPTING", () => new Fixture(student, projectStatus = ProjectStatus.RecruitmentCompleted)),
    ("ROLE_FULL", () => new Fixture(student, free = false)),
    ("INSUFFICIENT_PERMISSIONS", () => new Fixture(mentor)),
    ("NOT_A_STUDENT", () => new Fixture(student.copy(roles = Set.empty)))
  ).foreach: (code, fixture) =>
    test(s"application rejected with $code is never persisted"):
      val f = fixture()
      f.create(applyRequest).map: result =>
        assertEquals(result.left.map(_.code), Left(code))
        f.assertNoChanges()
        if code == "TOO_MANY_ACTIVE_APPLICATIONS" then assertEquals(f.projects.getProjectOwnerStatusByRoleId.times, 0)

  test("invitations use the selected student and do not consume the pending application limit"):
    val f = new Fixture(studentMentor, Invitation, pending = 5)
    f.create(inviteRequest).map: result =>
      val added = f.applications.create.calls.head
      assertEquals(result, Right(CreateApplicationResponse(added.applicationID)))
      assertEquals(added, f.record.copy(applicationID = added.applicationID, createdAt = added.createdAt))
      assertEquals(f.applications.countPendingApplications.times, 0)

  List(
    ("STUDENT_ID_REQUIRED", () => new Fixture(mentor), inviteRequest.copy(studentId = None)),
    ("ACCESS_DENIED", () => new Fixture(user(otherId, Mentor(otherId))), inviteRequest),
    ("NOT_A_STUDENT", () => new Fixture(mentor), inviteRequest),
    ("WRONG_COURSE", () => new Fixture(studentMentor, projectType = ProjectType.Real), inviteRequest),
    ("PROJECT_NOT_ACCEPTING", () => new Fixture(studentMentor, projectStatus = ProjectStatus.Pending), inviteRequest),
    ("ROLE_FULL", () => new Fixture(studentMentor, free = false), inviteRequest)
  ).foreach: (code, fixture, request) =>
    test(s"invitation rejected with $code is never persisted"):
      val f = fixture()
      f.create(request).map: result =>
        assertEquals(result.left.map(_.code), Left(code))
        f.assertNoChanges()

  List((Application, student, mentor), (Invitation, mentor, student)).foreach: (kind, sender, recipient) =>
    test(s"only the sender can cancel a pending $kind and only the recipient can reject it"):
      val cancel = new Fixture(sender, kind)
      val reject = new Fixture(recipient, kind)
      for
        cancelled <- cancel.transition(Cancelled)
        rejected <- reject.transition(Rejected)
      yield
        assertEquals(cancelled, Right(()))
        assertEquals(rejected, Right(()))
        assertEquals(cancel.applications.updateStatus.calls, List((applicationId, Cancelled)))
        assertEquals(reject.applications.updateStatus.calls, List((applicationId, Rejected)))
        assertEquals(reject.applications.approve.times, 0)

    test(s"$kind cannot be cancelled or approved by an unrelated student or owner with the same permissions"):
      val outsider = user(otherId, Mentor(otherId), studentRole(otherId, Course.First))
      val f = new Fixture(outsider, kind)
      for
        cancelled <- f.transition(Cancelled)
        approved <- f.transition(Approved)
      yield
        assertEquals(cancelled.left.map(_.code), Left("ACCESS_DENIED"))
        assertEquals(approved.left.map(_.code), Left("ACCESS_DENIED"))
        f.assertNoChanges()

    test(s"closed, missing or already handled $kind cannot be updated"):
      val f = new Fixture(recipient, kind, Approved)
      val missing = new Fixture(recipient, kind)
      missing.applications.findById.returnsWith(ok(None))
      val invalid = new Fixture(recipient, kind)
      for
        repeated <- f.transition(Rejected)
        absent <- missing.transition(Approved)
        closed <- invalid.transition(Closed)
      yield
        assertEquals(repeated.left.map(_.code), Left("INVALID_APPLICATION_STATUS"))
        assertEquals(absent.left.map(_.code), Left("APPLICATION_NOT_FOUND"))
        assertEquals(closed.left.map(_.code), Left("INVALID_STATUS"))
        List(f, missing, invalid).foreach(_.assertNoChanges())

    test(s"$kind approval checks participation before reserving a place"):
      val f = new Fixture(recipient, kind)
      f.applications.isAcceptedInOtherProject.returnsWith(ok(true))
      f.transition(Approved).map: result =>
        assertEquals(result.left.map(_.code), Left("ALREADY_IN_PROJECT"))
        assertEquals(f.applications.isAcceptedInOtherProject.calls, List((studentId, projectId)))
        f.assertNoChanges()

    List((false, false), (true, false), (true, true)).foreach: (approved, free) =>
      test(s"$kind approval result ($approved, $free) closes other records only when taking the last place"):
        val f = new Fixture(recipient, kind)
        f.applications.approve.returnsWith(ok((approved = approved, hasFreeSpots = free)))
        f.transition(Approved).map: result =>
          if approved then assertEquals(result, Right(()))
          else assertEquals(result.left.map(_.code), Left("ROLE_FULL"))
          assertEquals(f.applications.approve.calls, List((applicationId, studentId, roleId)))
          assertEquals(f.applications.closePendingForRole.calls, Option.when(approved && !free)(roleId).toList)
          assertEquals(f.applications.updateStatus.times, 0)

  test("listing chooses the caller's side, forwards filters, and preserves server pagination"):
    val f = new Fixture(student)
    val page = FindUserApplicationsResult(List(f.record), 41L, 10, 5)
    f.applications.findAsStudent.returnsWith(ok(page))
    f.applications.findAsOwner.returnsWith(ok(page.copy(applications = Nil, total = 0L)))
    for
      sent <- f.service.listApplications(studentId, ApplicationListMode.AsStudent, Some(Application), Some(Pending), Some(projectId), 10, 5).value
      received <- f.service.listApplications(ownerId, ApplicationListMode.AsOwner, None, None, None, 10, 5).value
    yield
      assertEquals(f.applications.findAsStudent.calls, List((studentId, Some(Application), Some(Pending), Some(projectId), 10, 5)))
      assertEquals(f.applications.findAsOwner.calls, List((ownerId, None, None, None, 10, 5)))
      val expected = ListApplicationsResponse(List(f.record), 41L, 10, 5)
      assertEquals(sent, Right(expected))
      assertEquals(expected.asJson.as[ListApplicationsResponse], Right(expected))
      assertEquals(received, Right(ListApplicationsResponse(Nil, 0L, 10, 5)))
