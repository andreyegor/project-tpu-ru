package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import munit.CatsEffectSuite

import java.sql.DriverManager
import java.time.Instant
import java.util.UUID
import scala.io.Source
import scala.util.Using

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.user.UserId

class ProjectTeamPeriodsSpec extends CatsEffectSuite:
  test("migration preserves joined_at and rejoining opens a separate period for the same seat"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    val schema = "team_" + UUID.randomUUID().toString.replace("-", "")
    val database = for
      connection <- Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get)))
      statement <- Resource.fromAutoCloseable(IO.blocking(connection.createStatement()))
      _ <- Resource.make(IO.blocking(statement.execute(s"CREATE SCHEMA $schema")))(
        _ => IO.blocking(statement.execute(s"DROP SCHEMA $schema CASCADE")).void
      )
    yield (connection, statement)

    database.use: (connection, statement) =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val projects = ProjectDoobie.impl(xa)
      val applications = ApplicationDoobie.impl(xa)
      val project = ProjectId.unsafe("project1")
      val role = ProjectRoleId.unsafe("role000000000001")
      val student = UserId(7)
      val setup = IO.blocking:
        statement.execute(s"SET search_path TO $schema")
        statement.execute("""
          CREATE TABLE projects (project_id text PRIMARY KEY);
          INSERT INTO projects VALUES ('project1');
          CREATE TABLE project_roles (project_id text, role_id text PRIMARY KEY, places_count int);
          INSERT INTO project_roles VALUES ('project1','role000000000001',1);
          CREATE TABLE project_role_places (role_id text, user_id int, joined_at timestamptz, PRIMARY KEY(role_id,user_id));
          INSERT INTO project_role_places VALUES ('role000000000001',7,'2020-09-03 00:00:00+00');
          CREATE TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
          INSERT INTO project_role_applications_statuses_catalog VALUES (1,'Approved'), (2,'Rejected'), (3,'Pending');
          CREATE TABLE project_role_applications (application_id text, role_id text, user_id int, application_status_id int);
          INSERT INTO project_role_applications VALUES ('application00001','role000000000001',7,1),
            ('application00002','role000000000001',7,3)
        """)
        val migration = Using.resource(Source.fromResource("db/migration/V15__project_team_periods.sql"))(_.mkString)
        statement.execute(s"BEGIN; $migration COMMIT;")

      def memberAt(at: Instant) =
        sql"""SELECT user_id FROM project_team_periods
              WHERE project_id = 'project1' AND role_id = 'role000000000001'
                AND joined_at <= $at AND (left_at IS NULL OR left_at > $at)""".query[Int].to[List].transact(xa)

      for
        _ <- setup
        removed <- projects.removeTeamMember(project, student).value
        empty <- projects.findTeam(project).value
        approved <- applications.approve(ProjectRoleApplicationId.unsafe("application00002"), student, role).value
        team <- projects.findTeam(project).value
        periods <- sql"SELECT joined_at, left_at FROM project_team_periods ORDER BY period_id"
          .query[(Instant, Option[Instant])].to[List].transact(xa)
        before <- memberAt(Instant.parse("2020-09-05T00:00:00Z"))
        between <- memberAt(periods.head._2.get)
        after <- memberAt(periods.last._1)
      yield
        assertEquals(removed, Right(1))
        assertEquals(empty, Right(Nil))
        assertEquals(approved, Right((approved = true, hasFreeSpots = false)))
        assertEquals(team, Right(List(student)))
        assertEquals(periods.size, 2)
        assertEquals(periods.head._1, Instant.parse("2020-09-03T00:00:00Z"))
        assertEquals(periods.last._2, None)
        assertEquals(before, List(7))
        assertEquals(between, Nil)
        assertEquals(after, List(7))
