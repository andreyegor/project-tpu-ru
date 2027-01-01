package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.sql.DriverManager
import java.time.LocalDate
import java.time.ZoneOffset

import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.project.ProjectStatusSnapshot
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.infra.repository.ProjectDoobie

class AdvanceProjectStatusJobSpec extends CatsEffectSuite, Stubs:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  test("the job checks the team only when the second checkpoint has been reached"):
    val repo = stub[ProjectRepository[IO]]
    val today = LocalDate.now(ZoneOffset.UTC)
    val first = ProjectCheckpoint(SafeString.trust("Recruitment"), today.minusDays(1))
    val start = ProjectCheckpoint(SafeString.trust("Start"), today)
    val due = ProjectStatusSnapshot(ProjectId.unsafe("start001"), ProjectStatus.RecruitmentCompleted, List(first, start))
    val future = due.copy(id = ProjectId.unsafe("later001"), checkpoints = List(first, start.copy(deadline = today.plusDays(1))))
    repo.findAllStatusSnapshots.returnsWith(EitherT.pure(List(due, future)))
    repo.startOrMarkNotImplemented.returnsWith(EitherT.pure(()))

    AdvanceProjectStatusJob.run(repo).map: _ =>
      assertEquals(repo.startOrMarkNotImplemented.calls, List(due.id))

  test("on the start date only occupied places count, and only pending applications of empty projects close"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val setup = sql"""
        CREATE TEMP TABLE project_statuses_catalog (status_id int, status_name text);
        INSERT INTO project_statuses_catalog VALUES (1,'RecruitmentCompleted'), (2,'InProgress'), (3,'NotImplemented');
        CREATE TEMP TABLE projects (project_id text, status_id int, checkpoint_id text, approved_at timestamptz, moderator_comment text, deleted_at timestamptz);
        CREATE TEMP VIEW active_projects AS SELECT * FROM projects WHERE deleted_at IS NULL;
        INSERT INTO projects VALUES ('empty001',1,'now'), ('pending1',1,'now'), ('full0001',1,'now'), ('future01',1,'later'), ('deleted1',1,'now');
        CREATE TEMP TABLE checkpoint_items (checkpoints_id text, title text, deadline date);
        SET TIME ZONE 'UTC';
        INSERT INTO checkpoint_items VALUES ('now','A',current_date-1), ('now','B',current_date),
          ('later','A',current_date), ('later','B',current_date+1);
        CREATE TEMP TABLE project_roles (project_id text, role_id int, places_count int);
        INSERT INTO project_roles VALUES ('pending1',1,1), ('full0001',2,1), ('future01',3,1);
        CREATE TEMP TABLE project_role_places (role_id int, user_id int);
        INSERT INTO project_role_places VALUES (2,1);
        CREATE TEMP TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
        INSERT INTO project_role_applications_statuses_catalog VALUES (1,'Pending'), (2,'Closed'), (3,'Rejected'), (4,'Approved');
        CREATE TEMP TABLE project_role_applications (role_id int, application_status_id int, decided_at timestamptz);
        INSERT INTO project_role_applications VALUES (1,1), (1,1), (1,3), (2,4), (3,1)
      """.update.run
      for
        _ <- setup.transact(xa)
        repo = ProjectDoobie.impl(xa)
        deleted = ProjectId.unsafe("deleted1")
        result <- repo.delete(deleted).value
        repeated <- repo.delete(deleted).value
        active <- repo.findAllIds().value
        _ <- AdvanceProjectStatusJob.run(repo)
        projects <- sql"SELECT project_id, status_id FROM projects".query[(String, Int)].to[List].transact(xa)
        applications <- sql"SELECT role_id, application_status_id, decided_at IS NOT NULL FROM project_role_applications ORDER BY 1, 2"
          .query[(Int, Int, Boolean)].to[List].transact(xa)
      yield
        assertEquals(result, Right(()))
        assertEquals(repeated.left.map(_.code), Left("PROJECT_NOT_FOUND"))
        assert(active.exists(ids => ids.size == 4 && !ids.contains(deleted)))
        assertEquals(projects.toMap, Map("empty001" -> 3, "pending1" -> 3, "full0001" -> 2, "future01" -> 1, "deleted1" -> 1))
        assertEquals(applications, List((1, 2, true), (1, 2, true), (1, 3, false), (2, 4, false), (3, 1, false)))
