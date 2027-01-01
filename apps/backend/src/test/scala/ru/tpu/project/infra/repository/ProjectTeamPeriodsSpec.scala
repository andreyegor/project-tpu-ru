package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import munit.CatsEffectSuite
import scala.io.Source
import scala.util.Using

import java.sql.DriverManager
import java.time.Instant
import java.util.UUID

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.user.UserId

class ProjectTeamPeriodsSpec extends CatsEffectSuite:
  private val project = ProjectId.unsafe("project1")
  private val role = ProjectRoleId.unsafe("role000000000001")
  private val student = UserId(7)
  private val admin = UserId(1)

  // A separate schema allows the repositories to commit real transactions without
  // touching the local stand's tables. Each test migrates the same pre-existing seats.
  private def withTeam(check: Transactor[IO] => IO[Unit]): IO[Unit] =
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    val schema = "team_" + UUID.randomUUID().toString.replace("-", "")
    val database =
      for
        connection <- Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get)))
        statement <- Resource.fromAutoCloseable(IO.blocking(connection.createStatement()))
        _ <- Resource.make(IO.blocking(statement.execute(s"CREATE SCHEMA $schema"))): _ =>
          IO.blocking:
            if !connection.getAutoCommit then connection.rollback()
            connection.setAutoCommit(true)
            statement.execute(s"DROP SCHEMA $schema CASCADE")
            ()
      yield (connection, statement)

    database.use: (connection, statement) =>
      val setup = IO.blocking:
        connection.setAutoCommit(false)
        statement.execute(s"SET search_path TO $schema")
        statement.execute("""
          CREATE TABLE projects (project_id text PRIMARY KEY, deleted_at timestamptz);
          CREATE VIEW active_projects AS SELECT * FROM projects WHERE deleted_at IS NULL;
          INSERT INTO projects VALUES ('project1'), ('project2');
          CREATE TABLE project_roles (project_id text, role_id text PRIMARY KEY, places_count int, deleted_at timestamptz);
          INSERT INTO project_roles VALUES ('project1','role000000000001',2),
            ('project1','role000000000002',1), ('project2','role000000000003',1);
          CREATE TABLE project_role_places (role_id text REFERENCES project_roles ON DELETE CASCADE,
            user_id int, joined_at timestamptz, PRIMARY KEY(role_id,user_id));
          INSERT INTO project_role_places VALUES ('role000000000001',7,'2020-09-03 00:00:00+00'),
            ('role000000000002',7,'2020-09-04 00:00:00+00'), ('role000000000003',7,'2020-09-05 00:00:00+00'),
            ('role000000000001',8,'2020-09-06 00:00:00+00');
          CREATE TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
          INSERT INTO project_role_applications_statuses_catalog VALUES (1,'Approved'), (2,'Rejected'), (3,'Pending');
          CREATE TABLE project_role_applications (application_id text, role_id text, user_id int,
            application_type text, application_status_id int, decided_at timestamptz);
          INSERT INTO project_role_applications VALUES ('application00001','role000000000001',7,'Application',1),
            ('application00002','role000000000001',7,'Application',3),
            ('application00003','role000000000001',8,'Invitation',1),
            ('application00004','role000000000001',9,'Application',2)
        """)
        val migration = Using.resource(Source.fromResource("db/migration/V15__project_team_periods.sql"))(_.mkString)
        statement.execute(migration)
        connection.commit()
        connection.setAutoCommit(true)
      setup *> check(Transactor.fromConnection[IO](connection, None))

  test("migration keeps joined_at and rejoining opens a separate period for the same seat"):
    withTeam: xa =>
      val projects = ProjectDoobie.impl(xa)
      val applications = ApplicationDoobie.impl(xa)
      def memberAt(at: Instant) =
        sql"""SELECT EXISTS (SELECT 1 FROM project_team_periods
              WHERE project_id = $project AND role_id = $role AND user_id = $student
                AND joined_at <= $at AND (left_at IS NULL OR left_at > $at))""".query[Boolean].unique.transact(xa)

      for
        removed <- projects.removeTeamMember(project, student, admin, None).value
        empty <- projects.findTeam(project).value
        approved <- applications.approve(ProjectRoleApplicationId.unsafe("application00002"), student, role).value
        team <- projects.findTeam(project).value
        periods <- sql"""
          SELECT joined_at, left_at FROM project_team_periods
          WHERE role_id = $role AND user_id = $student ORDER BY period_id
        """.query[(Instant, Option[Instant])].to[List].transact(xa)
        before <- memberAt(Instant.parse("2020-09-05T00:00:00Z"))
        between <- memberAt(periods.head._2.get)
        after <- memberAt(periods.last._1)
      yield
        assertEquals(removed, Right(2))
        assertEquals(empty, Right(List(UserId(8))))
        assertEquals(approved, Right((approved = true, hasFreeSpots = false)))
        assertEquals(team.map(_.toSet), Right(Set(student, UserId(8))))
        assertEquals(periods.size, 2)
        assertEquals(periods.head._1, Instant.parse("2020-09-03T00:00:00Z"))
        assertEquals(periods.last._2, None)
        assert(before && !between && after)

  test("one exclusion closes two periods at the event time, and the next transaction has no actor"):
    withTeam: xa =>
      val projects = ProjectDoobie.impl(xa)
      for
        removed <- projects.removeTeamMember(project, student, admin, Some("Причина")).value
        repeated <- projects.removeTeamMember(project, student, admin, None).value
        events <- sql"""
          SELECT project_id, user_id, event_type, initiated_by, reason FROM project_team_events
        """.query[(String, Int, String, Int, String)].to[List].transact(xa)
        periods <- sql"""
          SELECT p.role_id, p.left_at = e.occurred_at FROM project_team_periods p
          JOIN project_team_events e ON p.exit_event_id = e.event_id
          ORDER BY p.role_id
        """.query[(String, Boolean)].to[List].transact(xa)
        active <- sql"SELECT role_id, user_id FROM project_role_places ORDER BY role_id"
          .query[(String, Int)].to[List].transact(xa)
        _ <- sql"DELETE FROM project_roles WHERE project_id = 'project2'".update.run.transact(xa)
        cascade <- sql"""
          SELECT left_at IS NOT NULL AND exit_event_id IS NULL FROM project_team_periods WHERE project_id = 'project2'
        """.query[Boolean].unique.transact(xa)
        count <- sql"SELECT count(*) FROM project_team_events".query[Long].unique.transact(xa)
      yield
        assertEquals(removed, Right(2))
        assertEquals(repeated, Right(0))
        assertEquals(events, List(("project1", 7, "Excluded", 1, "Причина")))
        assertEquals(periods, List(("role000000000001", true), ("role000000000002", true)))
        assertEquals(active, List(("role000000000001", 8), ("role000000000003", 7)))
        assert(cascade)
        assertEquals(count, 1L)

  test("a stale exclusion request for a deleted project cannot create an event"):
    withTeam: xa =>
      val projects = ProjectDoobie.impl(xa)
      for
        _ <- sql"UPDATE projects SET deleted_at = clock_timestamp() WHERE project_id = $project".update.run.transact(xa)
        result <- projects.removeTeamMember(project, student, admin, None).value
        count <- sql"SELECT count(*) FROM project_team_events".query[Long].unique.transact(xa)
      yield
        assert(result.left.exists(_.isInstanceOf[RepositoryError.NotFound]))
        assertEquals(count, 0L)

  test("exclusion frees the seat and preserves earlier application and invitation decisions"):
    withTeam: xa =>
      val projects = ProjectDoobie.impl(xa)
      for
        full <- projects.hasFreeSpots(role).value
        removed <- projects.removeTeamMember(project, student, admin, None).value
        available <- projects.hasFreeSpots(role).value
        invited <- projects.removeTeamMember(project, UserId(8), admin, None).value
        history <- sql"""
          SELECT user_id, application_type, application_status_name FROM project_role_applications
          JOIN project_role_applications_statuses_catalog USING (application_status_id)
          ORDER BY application_id
        """.query[(Int, String, String)].to[List].transact(xa)
      yield
        assertEquals(full, Right(false))
        assertEquals(removed, Right(2))
        assertEquals(available, Right(true))
        assertEquals(invited, Right(1))
        assertEquals(history,
          List(
            (7, "Application", "Approved"),
            (7, "Application", "Pending"),
            (8, "Invitation", "Approved"),
            (9, "Application", "Rejected"),
          ))
