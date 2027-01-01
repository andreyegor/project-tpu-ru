package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite

import java.sql.DriverManager
import scala.io.Source
import scala.util.Using

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId

class TeamExclusionSpec extends CatsEffectSuite:
  test("one exclusion closes two periods, preserves other memberships and cannot be repeated"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val repo = ProjectDoobie.impl(xa)
      val setup = sql"""
        CREATE TEMP TABLE projects (project_id text);
        SET search_path TO pg_temp;
        INSERT INTO projects VALUES ('project1'), ('project2');
        CREATE TEMP TABLE project_roles (role_id text, project_id text);
        INSERT INTO project_roles VALUES ('a','project1'), ('b','project1'), ('c','project2');
        CREATE TEMP TABLE project_role_places (role_id text, user_id int, joined_at timestamptz);
        INSERT INTO project_role_places VALUES ('a',2,'2025-01-01'), ('b',2,'2025-01-02'),
          ('c',2,'2025-01-03'), ('a',3,'2025-01-04');
        CREATE TEMP TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
        CREATE TEMP TABLE project_role_applications (role_id text, user_id int, application_status_id int)
      """.update.run
      def remove(reason: Option[String]) =
        repo.removeTeamMember(ProjectId.unsafe("project1"), UserId(2), UserId(1), reason).value

      for
        _ <- setup.transact(xa)
        _ <- IO.blocking:
          val migration = Using.resource(Source.fromResource("db/migration/V15_177__team_exclusions.sql"))(_.mkString)
          Using.resource(connection.createStatement())(_.execute(migration))
        removed <- remove(Some("Причина"))
        repeated <- remove(None)
        events <- sql"""
          SELECT project_id, user_id, event_type, initiated_by, reason, occurred_at <= now()
          FROM project_team_events
        """.query[(String, Int, String, Int, String, Boolean)].to[List].transact(xa)
        periods <- sql"""
          SELECT role_id, joined_at::date::text, joined_at <= occurred_at
          FROM project_team_ended_periods JOIN project_team_events USING (event_id) ORDER BY role_id
        """.query[(String, String, Boolean)].to[List].transact(xa)
        active <- sql"SELECT role_id, user_id FROM project_role_places ORDER BY role_id"
          .query[(String, Int)].to[List].transact(xa)
      yield
        assertEquals(removed.toOption, Some(2))
        assertEquals(repeated.toOption, Some(0))
        assertEquals(events, List(("project1", 2, "Excluded", 1, "Причина", true)))
        assertEquals(periods, List(("a", "2025-01-01", true), ("b", "2025-01-02", true)))
        assertEquals(active, List(("a", 3), ("c", 2)))
