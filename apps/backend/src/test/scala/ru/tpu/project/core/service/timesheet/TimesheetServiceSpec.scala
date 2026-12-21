package ru.tpu.project.core.service.timesheet

import cats.effect.IO
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.repository.project.ProjectOverrideRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.sprint.*
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.StudyProject
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.project.sprint.GradingState.*
import ru.tpu.project.core.domain.project.sprint.dto.*
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.mentor.Mentor

class TimesheetServiceSpec extends CatsEffectSuite, Stubs:
  private val midnight = start.atStartOfDay(ZoneOffset.UTC).toInstant
  private def day(offset: Long): Instant = midnight.plus(Duration.ofDays(offset))
  private val entry = StudentHoursInput(studentId, WeekNumber.First, hours(7))
  private val weekTwo = entry.copy(weekNumber = WeekNumber.Second)

  private class Fixture(
    val now: Instant,
    actor: User = mentor,
    currentProject: StudyProject = project,
    active: List[User] = List(student),
    graded: List[(UserId, WeekNumber, WorkHours)] = Nil,
    overdue: Boolean = false,
    unlocked: Boolean = false
  ):
    val projects = stub[ProjectRepository[IO]]
    val users = stub[UserRepository[IO]]
    val sprints = stub[SprintRepository[IO]]
    val records = stub[SprintStudentHoursRepository[IO]]
    val overrides = stub[ProjectOverrideRepository[IO]]

    (users.find(_: UserId)).returnsWith(ok(Some(actor)))
    users.findMany.returnsWith(ok(active))
    projects.find.returnsWith(ok(Some(currentProject)))
    sprints.find.returnsWith(ok(Some(first)))
    records.findActiveStudentIds.returnsWith(ok(active.map(_.userId)))
    records.findHoursForSprint.returnsWith(ok(graded))
    records.hasUngradedPastSprints.returnsWith(ok(overdue))
    records.submitHoursBatch.returnsWith(ok(HoursSubmitOutcome.Applied))
    overrides.isOverrideActive.returnsWith(ok(unlocked))
    overrides.saveOverride.returnsWith(ok(()))
    val service = TimesheetService.impl(projects, sprints, records, overrides, users, Clock.fixed(now, ZoneOffset.UTC))
    def status = service.getGradingStatus(projectId, first.sprintId, actor.userId).value
    def submit(inputs: StudentHoursInput*) =
      service.submitSprintHours(projectId, first.sprintId, SubmitSprintHoursPayload(inputs.toList), actor.userId).value
    def summary = service.getProjectTimesheetSummary(projectId, actor.userId).value
    def unblock = service.unblockProject(projectId, actor.userId).value

  List(
    (day(3).minusNanos(1), LockedBeforeMidweek, LockedBeforeMidweek),
    (day(3), Open, LockedBeforeMidweek),
    (day(7).minusNanos(1), Open, LockedBeforeMidweek),
    (day(7), WarningNeedsGrading, LockedBeforeMidweek),
    (day(10).minusNanos(1), WarningNeedsGrading, LockedBeforeMidweek),
    (day(10), DangerNeedsGrading, Open),
    (day(14).minusNanos(1), DangerNeedsGrading, Open),
    (day(14), BlockedOverdue, BlockedOverdue)
  ).foreach: (when, w1, w2) =>
    test(s"grading status at $when includes both weeks and the most severe state"):
      val f = new Fixture(when)
      f.status.map: result =>
        val expected = SprintGradingStatusResponse(first.sprintId, w1,
          List(
            StudentGradingStatus(studentId, "Смирнов Алексей",
              List(
                WeekGradingStatus(WeekNumber.First, None, w1),
                WeekGradingStatus(WeekNumber.Second, None, w2)
              ))
          ))
        assertEquals(result, Right(expected))
        assertEquals(expected.asJson.as[SprintGradingStatusResponse], Right(expected))
        assertEquals(f.records.hasUngradedPastSprints.calls, List((projectId, start, second.endDate, List(studentId), when.atOffset(ZoneOffset.UTC).toLocalDate)))
        assertEquals(f.overrides.isOverrideActive.calls, List((projectId, when)))

  List(
    (day(3).minusNanos(1), List(entry), Some("WEEK_NOT_OPEN_FOR_GRADING")),
    (day(3), List(entry), None),
    (day(10).minusNanos(1), List(entry, weekTwo), Some("WEEK_NOT_OPEN_FOR_GRADING")),
    (day(10), List(entry, weekTwo), None),
    (day(14).minusNanos(1), List(weekTwo), None),
    (day(14), List(weekTwo), Some("SPRINT_CLOSED"))
  ).foreach: (when, inputs, error) =>
    test(s"batch submission at $when commits all requested weeks or none"):
      val f = new Fixture(when)
      f.submit(inputs*).map: result =>
        assertEquals(result.left.toOption.map(_.code), error)
        val expected = if error.isDefined then Nil else List((first.sprintId, projectId, inputs, when))
        assertEquals(f.records.submitHoursBatch.calls, expected)

  test("zero hours close a week and a participant only sees their own hours"):
    val f = new Fixture(day(10), actor = student, active = List(student, other),
      graded = List((studentId, WeekNumber.First, hours(0)), (otherId, WeekNumber.Second, hours(9))))
    f.status.map: response =>
      val status = response.fold(throw _, identity)
      assertEquals(status.overallState, DangerNeedsGrading)
      assertEquals(status.students.map(_.studentId), List(studentId))
      assertEquals(status.students.head.weeks,
        List(
          WeekGradingStatus(WeekNumber.First, Some(hours(0)), Closed),
          WeekGradingStatus(WeekNumber.Second, None, Open)
        ))

  test("an empty roster has nothing to grade"):
    new Fixture(day(12), active = Nil).status.map: result =>
      assertEquals(result, Right(SprintGradingStatusResponse(first.sprintId, Closed, Nil)))

  test("a debt in another sprint blocks reading the overall state and prevents writes"):
    val f = new Fixture(day(10), overdue = true)
    for
      status <- f.status
      write <- f.submit(weekTwo)
    yield
      assertEquals(status.map(_.overallState), Right(BlockedOverdue))
      assertEquals(write.left.map(_.code), Left("PROJECT_BLOCKED"))
      assertEquals(f.records.submitHoursBatch.times, 0)

  test("active override reopens past sprints even with debt, but never unlocks the second week early"):
    val past = new Fixture(day(15), overdue = true, unlocked = true)
    val early = new Fixture(day(9), unlocked = true)
    for
      status <- past.status
      accepted <- past.submit(entry)
      denied <- early.submit(weekTwo)
    yield
      assertEquals(status.map(_.students.head.weeks.map(_.state)), Right(List(DangerNeedsGrading, DangerNeedsGrading)))
      assertEquals(accepted, Right(()))
      assertEquals(denied.left.map(_.code), Left("WEEK_NOT_OPEN_FOR_GRADING"))
      assertEquals(early.records.submitHoursBatch.times, 0)

  test("the administrator grants exactly fourteen days and a mentor cannot grant an override"):
    val allowed = new Fixture(day(20), actor = admin)
    val denied = new Fixture(day(20))
    for
      result <- allowed.unblock
      forbidden <- denied.unblock
    yield
      assertEquals(result, Right(()))
      assertEquals(allowed.overrides.saveOverride.calls, List(ProjectOverride(projectId, day(34), adminId, day(20))))
      assertEquals(forbidden.left.map(_.code), Left("FORBIDDEN"))
      assertEquals(denied.overrides.saveOverride.times, 0)

  test("a grader of other projects, an owner without grading rights and a participant cannot submit"):
    val outsider = user(otherId, Mentor(otherId))
    val ownerWithoutRights = mentor.copy(capabilities = Set.empty)
    val fixtures = List(outsider, ownerWithoutRights, student).map(actor => new Fixture(day(10), actor))
    import cats.syntax.all.*
    fixtures.traverse_ : f =>
      f.submit(entry).map: result =>
        assertEquals(result.left.map(_.code), Left("FORBIDDEN"))
        assertEquals(f.records.submitHoursBatch.times, 0)

  test("the administrator may grade on behalf of a mentor, but cannot include non-members"):
    val f = new Fixture(day(10), actor = admin)
    for
      denied <- f.submit(entry, weekTwo.copy(studentId = otherId))
      accepted <- f.submit(entry)
    yield
      assertEquals(denied.left.map(_.code), Left("STUDENTS_NOT_IN_PROJECT"))
      assertEquals(accepted, Right(()))
      assertEquals(f.records.submitHoursBatch.calls, List((first.sprintId, projectId, List(entry), f.now)))

  test("a decrease is returned as a validation error, repository errors pass through"):
    val f = new Fixture(day(10))
    val failure = RepositoryError.Conflict("CONCURRENT_CHANGE", "Conflict")
    f.records.submitHoursBatch.returnsWith(ok(HoursSubmitOutcome.DecreaseRejected(studentId, WeekNumber.First, hours(8), hours(7))))
    for
      decrease <- f.submit(entry)
      _ = f.records.submitHoursBatch.returnsWith(cats.data.EitherT.leftT(failure))
      conflict <- f.submit(entry)
    yield
      assertEquals(decrease.left.map(_.code), Left("HOURS_DECREASE_NOT_SUPPORTED"))
      assertEquals(conflict, Left(failure))

  test("a single checkpoint qualifies when the sprint ends on its deadline"):
    val f = new Fixture(day(12), currentProject = project.copy(checkpoints = checkpoints(first.endDate)))
    f.submit(entry).map: result =>
      assertEquals(result, Right(()))
      assertEquals(f.records.hasUngradedPastSprints.calls, List((projectId, first.endDate, first.endDate, List(studentId), start.plusDays(12))))

  List(
    (checkpoints(), "NO_CHECKPOINTS"),
    (checkpoints(start, second.startDate, second.endDate), "SPRINT_OUT_OF_PROJECT_RANGE"),
    (checkpoints(start.minusDays(1)), "SPRINT_OUT_OF_PROJECT_RANGE")
  ).foreach: (points, code) =>
    test(s"invalid period with ${points.checkpoints.length} checkpoints fails on read and write"):
      val f = new Fixture(day(10), currentProject = project.copy(checkpoints = points))
      for
        read <- f.status
        write <- f.submit(entry)
      yield
        assertEquals(read.left.map(_.code), Left(code))
        assertEquals(write.left.map(_.code), Left(code))
        assertEquals(f.records.findActiveStudentIds.times, 0)
        assertEquals(f.records.submitHoursBatch.times, 0)

  private def summaryFixture(actor: User): Fixture =
    val f = new Fixture(day(20), actor)
    f.sprints.findByDateRange.returnsWith(ok(List(second, first)))
    f.records.findHoursForProject.returnsWith(ok(List(
      (studentId, first.sprintId, WeekNumber.First, hours(0)),
      (studentId, first.sprintId, WeekNumber.Second, hours(8)),
      (studentId, second.sprintId, WeekNumber.Second, hours(4)),
      (otherId, first.sprintId, WeekNumber.First, hours(5))
    )))
    f.users.findMany.returnsWith(ok(List(student, other)))
    f

  test("summary sorts sprints, retains former team members and distinguishes zero from absent"):
    val f = summaryFixture(mentor)
    f.summary.map: result =>
      val summary = result.fold(throw _, identity)
      assertEquals(f.users.findMany.calls, List(List(studentId, otherId)))
      assertEquals(summary.students.map(s => s.studentId -> s.totalHours), List(studentId -> 12, otherId -> 5))
      assertEquals(summary.students.head.sprints,
        List(
          StudentSprintHoursSummary(first.sprintId, List(Some(hours(0)), Some(hours(8))), 8),
          StudentSprintHoursSummary(second.sprintId, List(None, Some(hours(4))), 4)
        ))
      assertEquals(summary.asJson.as[ProjectTimesheetSummaryResponse], Right(summary))

  test("a former participant sees only their own summary and cannot view the active roster"):
    val f = summaryFixture(other)
    for
      summary <- f.summary
      status <- new Fixture(day(10), actor = other).status
      stranger <- summaryFixture(user(UserId(99))).summary
    yield
      assertEquals(summary.map(_.students.map(_.studentId)), Right(List(otherId)))
      assertEquals(status.left.map(_.code), Left("NOT_A_PROJECT_PARTICIPANT"))
      assertEquals(stranger.left.map(_.code), Left("NOT_A_PROJECT_PARTICIPANT"))

  test("unknown user, project and sprint fail before fetching hours"):
    val noUser = new Fixture(day(10))
    (noUser.users.find(_: UserId)).returnsWith(ok(None))
    val noProject = new Fixture(day(10))
    noProject.projects.find.returnsWith(ok(None))
    val noSprint = new Fixture(day(10))
    noSprint.sprints.find.returnsWith(ok(None))
    for
      userError <- noUser.status
      projectError <- noProject.submit(entry)
      sprintError <- noSprint.status
    yield
      assertEquals(userError.left.map(_.code), Left("USER_NOT_FOUND"))
      assertEquals(projectError.left.map(_.code), Left("PROJECT_NOT_FOUND"))
      assertEquals(sprintError.left.map(_.code), Left("SPRINT_NOT_FOUND"))
      List(noUser, noProject, noSprint).foreach(f => assertEquals(f.records.findActiveStudentIds.times, 0))
