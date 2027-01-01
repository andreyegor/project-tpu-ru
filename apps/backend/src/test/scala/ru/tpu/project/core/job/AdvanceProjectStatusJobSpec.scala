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
import scala.io.Source
import scala.util.Using

import java.sql.DriverManager
import java.time.LocalDate
import java.time.ZoneOffset

import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.project.ProjectStatusSnapshot
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.user.UserId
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

  private def installHistory =
    // PostgreSQL does not resolve unqualified function names in the temporary schema.
    val migration = Using.resource(Source.fromResource("db/migration/V21__project_status_history.sql"))(_.mkString)
    doobie.Fragment.const(migration.replace("FUNCTION record_project_status", "FUNCTION pg_temp.record_project_status")).update.run

  test("on the start date only occupied places count, and only pending applications of empty projects close"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val setup = sql"""
        SET search_path TO pg_temp;
        CREATE TEMP TABLE users (user_id int PRIMARY KEY);
        CREATE TEMP TABLE project_statuses_catalog (status_id int PRIMARY KEY, status_name text);
        INSERT INTO project_statuses_catalog VALUES (1,'RecruitmentCompleted'), (2,'InProgress'), (3,'NotImplemented');
        CREATE TEMP TABLE projects (project_id text PRIMARY KEY, status_id int, checkpoint_id text, approved_at timestamptz, moderator_comment text, deleted_at timestamptz);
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
        _ <- installHistory.transact(xa)
        repo = ProjectDoobie.impl(xa)
        deleted = ProjectId.unsafe("deleted1")
        result <- repo.delete(deleted).value
        repeated <- repo.delete(deleted).value
        active <- repo.findAllIds().value
        _ <- AdvanceProjectStatusJob.run(repo)
        transitions <- sql"SELECT project_id FROM project_status_history WHERE source = 'job' ORDER BY project_id"
          .query[String].to[List].transact(xa)
        projects <- sql"SELECT project_id, status_id FROM projects".query[(String, Int)].to[List].transact(xa)
        applications <- sql"SELECT role_id, application_status_id, decided_at IS NOT NULL FROM project_role_applications ORDER BY 1, 2"
          .query[(Int, Int, Boolean)].to[List].transact(xa)
      yield
        assertEquals(result, Right(()))
        assertEquals(repeated.left.map(_.code), Left("PROJECT_NOT_FOUND"))
        assert(active.exists(ids => ids.size == 4 && !ids.contains(deleted)))
        assertEquals(projects.toMap, Map("empty001" -> 3, "pending1" -> 3, "full0001" -> 2, "future01" -> 1, "deleted1" -> 1))
        assertEquals(applications, List((1, 2, true), (1, 2, true), (1, 3, false), (2, 4, false), (3, 1, false)))
        assertEquals(transitions, List("empty001", "full0001", "pending1"))

  test("rework preserves both Pending visits, failed moderation rolls back and the job advances only once"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val repo = ProjectDoobie.impl(xa)
      val id = ProjectId.unsafe("review01")
      val setup = sql"""
        SET search_path TO pg_temp;
        SET TIME ZONE 'UTC';
        CREATE TEMP TABLE users (user_id int PRIMARY KEY);
        INSERT INTO users VALUES (1), (2);
        CREATE TEMP TABLE project_statuses_catalog (status_id int PRIMARY KEY, status_name text);
        INSERT INTO project_statuses_catalog VALUES (1,'Pending'), (2,'NeedsRework'), (3,'Recruiting'), (4,'RecruitmentCompleted');
        CREATE TEMP TABLE projects (project_id text PRIMARY KEY, status_id int, checkpoint_id text, approved_at timestamptz, moderator_comment text, deleted_at timestamptz);
        CREATE TEMP VIEW active_projects AS SELECT * FROM projects WHERE deleted_at IS NULL;
        INSERT INTO projects VALUES ('legacy01',1,'now');
        CREATE TEMP TABLE checkpoint_items (checkpoints_id text, title text, deadline date);
        INSERT INTO checkpoint_items VALUES ('now','A',current_date-1), ('now','B',current_date+2)
      """.update.run
      import ProjectStatus.*
      def change(from: ProjectStatus, to: ProjectStatus, user: Int) =
        repo.updateStatus(id, from, to, Some(UserId(user)), None, None).value
      for
        _ <- setup.transact(xa)
        _ <- installHistory.transact(xa)
        _ <- sql"SELECT set_config('app.project_status_actor', '1', true)".query[String].unique
          .flatMap(_ => sql"INSERT INTO projects VALUES ('review01',1,'now')".update.run).transact(xa)
        failed <- change(Pending, Recruiting, 99)
        afterFailure <- sql"SELECT status_id FROM projects WHERE project_id = 'review01'".query[Int].unique.transact(xa)
        rework <- change(Pending, NeedsRework, 2)
        resubmit <- change(NeedsRework, Pending, 1)
        approve <- change(Pending, Recruiting, 2)
        _ <- AdvanceProjectStatusJob.run(repo)
        _ <- AdvanceProjectStatusJob.run(repo)
        stale <- change(Pending, NeedsRework, 2)
        history <- sql"""SELECT previous_status_id, new_status_id, source, actor_id
                         FROM project_status_history ORDER BY event_id"""
          .query[(Option[Int], Int, String, Option[Int])].to[List].transact(xa)
        current <- sql"SELECT status_id FROM projects WHERE project_id = 'review01'".query[Int].unique.transact(xa)
      yield
        assert(failed.isLeft)
        assertEquals(afterFailure, 1)
        assert(rework.isRight && resubmit.isRight && approve.isRight)
        assert(stale.isLeft)
        assertEquals(current, 4)
        assertEquals(history,
          List(
            (None, 1, "manual", Some(1)),
            (Some(1), 2, "manual", Some(2)),
            (Some(2), 1, "manual", Some(1)),
            (Some(1), 3, "manual", Some(2)),
            (Some(3), 4, "job", None)
          ))
