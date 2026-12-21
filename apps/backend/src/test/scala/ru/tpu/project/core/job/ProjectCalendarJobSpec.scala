package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.project.ProjectStatusSnapshot
import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus.*

class ProjectCalendarJobSpec extends CatsEffectSuite, Stubs:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  test("only the next due milestone is applied per project and completed projects are left alone"):
    val repo = stub[ProjectRepository[IO]]
    val today = LocalDate.now(ZoneOffset.UTC)
    val future = today.plusWeeks(1)
    val due = checkpoints(today.minusDays(2), today.minusDays(1), today).checkpoints
    val snapshots = List(
      ProjectStatusSnapshot(projectId, Recruiting, due),
      ProjectStatusSnapshot(ProjectId.random, RecruitmentCompleted, due),
      ProjectStatusSnapshot(ProjectId.random, InProgress, due),
      ProjectStatusSnapshot(ProjectId.random, Completed, due),
      ProjectStatusSnapshot(ProjectId.random, Recruiting, checkpoints(future).checkpoints),
      ProjectStatusSnapshot(ProjectId.random, RecruitmentCompleted, checkpoints(today, future).checkpoints),
      ProjectStatusSnapshot(ProjectId.random, InProgress, checkpoints(today, today, future).checkpoints),
      ProjectStatusSnapshot(ProjectId.random, InProgress, Nil),
      ProjectStatusSnapshot(ProjectId.random, RecruitmentCompleted, checkpoints(today).checkpoints)
    )
    repo.findAllStatusSnapshots.returnsWith(ok(snapshots))
    repo.updateStatus.returnsWith(ok(()))
    AdvanceProjectStatusJob.run(repo).map: _ =>
      assertEquals(repo.findAllStatusSnapshots.calls.map(_.toList), List(List(Recruiting, RecruitmentCompleted, InProgress)))
      assertEquals(repo.updateStatus.calls,
        List(
          (snapshots(0).id, RecruitmentCompleted, None, None),
          (snapshots(1).id, InProgress, None, None),
          (snapshots(2).id, Completed, None, None)
        ))

  test("failure to advance one project does not prevent attempts for the rest"):
    val repo = stub[ProjectRepository[IO]]
    val snapshots = List(projectId, ProjectId.random).map(id => ProjectStatusSnapshot(id, Recruiting, project.checkpoints.checkpoints))
    repo.findAllStatusSnapshots.returnsWith(ok(snapshots))
    repo.updateStatus.returnsWith(EitherT.leftT(RepositoryError.Conflict("CONCURRENT_CHANGE", "Conflict")))
    AdvanceProjectStatusJob.run(repo).map: _ =>
      assertEquals(repo.updateStatus.calls.map(_._1), snapshots.map(_.id))

  test("month range includes both endpoints across New Year and leap February"):
    val repo = stub[SprintRepository[IO]]
    repo.saveMany.returnsWith(ok(()))
    GenerateSprintsJob.runForMonthsRange(repo, YearMonth.of(2023, 12), YearMonth.of(2024, 2)).map: _ =>
      assertEquals(repo.saveMany.calls.map(_.map(_.sprintId.value)),
        List(List(
          "202312_S1", "202312_S2", "202401_S1", "202401_S2", "202402_S1", "202402_S2"
        )))
      assertEquals(repo.saveMany.calls.head.last.endDate, LocalDate.of(2024, 2, 29))

  test("an inverted interval cannot create spurious sprints and a zero lookahead only covers the current month"):
    val repo = stub[SprintRepository[IO]]
    repo.saveMany.returnsWith(ok(()))
    for
      _ <- GenerateSprintsJob.runForMonthsRange(repo, YearMonth.of(2024, 2), YearMonth.of(2024, 1))
      _ <- GenerateSprintsJob.run(repo, monthsAhead = 0)
    yield
      assertEquals(repo.saveMany.calls.map(_.size), List(0, 2))

  test("a failed status scan cannot trigger updates and the next run can recover"):
    val repo = stub[ProjectRepository[IO]]
    val error = RepositoryError.Conflict("READ_FAILED", "Status scan failed")
    val due = ProjectStatusSnapshot(projectId, Recruiting, project.checkpoints.checkpoints)
    repo.findAllStatusSnapshots.returnsWith(EitherT.leftT(error))
    repo.updateStatus.returnsWith(ok(()))
    for
      _ <- AdvanceProjectStatusJob.run(repo)
      _ = assertEquals(repo.updateStatus.times, 0)
      _ = repo.findAllStatusSnapshots.returnsWith(ok(List(due)))
      _ <- AdvanceProjectStatusJob.run(repo)
    yield
      assertEquals(repo.findAllStatusSnapshots.times, 2)
      assertEquals(repo.updateStatus.calls, List((projectId, RecruitmentCompleted, None, None)))

  test("a failed sprint write does not skip dates or change sprint IDs on the next run"):
    val repo = stub[SprintRepository[IO]]
    val month = YearMonth.of(2028, 2)
    repo.saveMany.returnsWith(EitherT.leftT(RepositoryError.Conflict("CONCURRENT_INSERT", "Concurrent generation")))
    for
      _ <- GenerateSprintsJob.runForMonthsRange(repo, month, month)
      _ = assertEquals(repo.saveMany.times, 1)
      _ = repo.saveMany.returnsWith(ok(()))
      _ <- GenerateSprintsJob.runForMonthsRange(repo, month, month)
    yield
      val periods = repo.saveMany.calls.map(_.map(s => (s.sprintId, s.startDate, s.endDate)))
      assertEquals(periods.size, 2)
      assertEquals(periods.head.map(_._1.value), List("202802_S1", "202802_S2"))
      assertEquals(periods.head, periods.last)
