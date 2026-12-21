package ru.tpu.project.core.service.sprint

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import java.time.LocalDate

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints

class SprintServiceSpec extends CatsEffectSuite, Stubs:
  private class Fixture(points: ProjectCheckpoints = project.checkpoints):
    val projects = stub[ProjectRepository[IO]]
    val sprints = stub[SprintRepository[IO]]
    projects.find.returnsWith(ok(Some(project.copy(checkpoints = points))))
    sprints.saveMany.returnsWith(ok(()))
    sprints.findByDateRange.returnsWith(ok(List(first, second)))
    val service = SprintService.impl(projects, sprints)
    def byProject = service.getSprintsByProject(projectId).value

  private val created = LocalDate.of(2023, 12, 31)
  List(
    (checkpoints(second.endDate, start.minusMonths(1), start), start, second.endDate, List("202402")),
    (checkpoints(second.endDate), created, second.endDate, List("202312", "202401", "202402")),
    (checkpoints(), created, LocalDate.of(2024, 4, 30), List("202312", "202401", "202402", "202403", "202404"))
  ).foreach: (points, from, to, months) =>
    test(s"project with ${points.checkpoints.length} checkpoints ensures all sprint pairs for $from to $to"):
      val f = new Fixture(points)
      f.byProject.map: result =>
        assertEquals(f.sprints.saveMany.calls.map(_.map(_.sprintId.value)), List(months.flatMap(m => List(s"${m}_S1", s"${m}_S2"))))
        assertEquals(f.sprints.findByDateRange.calls, List((from, to)))
        assertEquals(result.map(_.map(_.id)), Right(List(first.sprintId, second.sprintId)))

  test("generation fails before range lookup when project is missing or saving fails"):
    val missing = new Fixture()
    missing.projects.find.returnsWith(ok(None))
    val failing = new Fixture()
    val error = RepositoryError.Conflict("SAVE_FAILED", "Conflict")
    failing.sprints.saveMany.returnsWith(EitherT.leftT(error))
    for
      unknown <- missing.byProject
      failed <- failing.byProject
    yield
      assertEquals(unknown.left.map(_.code), Left("PROJECT_NOT_FOUND"))
      assertEquals(missing.sprints.saveMany.times, 0)
      assertEquals(failed, Left(error))
      assertEquals(failing.sprints.findByDateRange.times, 0)

  List((0, 1, "INVALID_YEAR"), (-1, 13, "INVALID_YEAR"), (2024, 0, "INVALID_MONTH"), (2024, 13, "INVALID_MONTH")).foreach: (year, month, code) =>
    test(s"invalid month request $year-$month is rejected without querying the store"):
      val f = new Fixture()
      f.service.getSprintsByMonth(Some(year), Some(month)).value.map: result =>
        assertEquals(result.left.map(_.code), Left(code))
        assertEquals(f.sprints.findByMonth.times, 0)

  test("current sprints are flagged, explicit month and default month are forwarded"):
    val f = new Fixture()
    f.sprints.findCurrentSprints.returnsWith(ok(List(first)))
    f.sprints.findByMonth.returnsWith(ok(List(first, second)))
    val before = LocalDate.now()
    for
      current <- f.service.getCurrentSprints.value
      month <- f.service.getSprintsByMonth(Some(2024), Some(2)).value
      _ <- f.service.getSprintsByMonth(None, None).value
    yield
      val possibleDates = Set(before, LocalDate.now())
      assertEquals(current, Right(List(SprintResponse.fromSprint(first, isCurrent = true))))
      assert(possibleDates.contains(f.sprints.findCurrentSprints.calls.head))
      assertEquals(month.map(_.map(_.id)), Right(List(first.sprintId, second.sprintId)))
      assertEquals(f.sprints.findByMonth.calls.head, (2024, 2))
      assert(possibleDates.map(d => (d.getYear, d.getMonthValue)).contains(f.sprints.findByMonth.calls.last))
