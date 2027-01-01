package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite

import java.sql.DriverManager

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.user.UserId

class TeamRemovalSpec extends CatsEffectSuite:
  test("removal frees both places without changing approval, invitation or rejection history"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val repo = ProjectDoobie.impl(xa)
      val project = ProjectId.unsafe("project1")
      val role = ProjectRoleId.unsafe("role000000000001")
      val setup = sql"""
        CREATE TEMP TABLE projects (project_id text);
        INSERT INTO projects VALUES ($project);
        CREATE TEMP TABLE project_roles (project_id text, role_id text, places_count int);
        INSERT INTO project_roles VALUES ($project, $role, 2);
        CREATE TEMP TABLE project_role_places (role_id text, user_id int);
        INSERT INTO project_role_places VALUES ($role, 2), ($role, 3);
        CREATE TEMP TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
        INSERT INTO project_role_applications_statuses_catalog VALUES (1,'Rejected'), (2,'Approved');
        CREATE TEMP TABLE project_role_applications (role_id text, user_id int, application_type text, application_status_id int);
        INSERT INTO project_role_applications VALUES
          ($role, 1, 'Application', 1), ($role, 2, 'Application', 1),
          ($role, 2, 'Application', 2), ($role, 3, 'Invitation', 2)
      """.update.run
      for
        _ <- setup.transact(xa)
        full <- repo.hasFreeSpots(role).value
        removed <- repo.removeTeamMember(project, UserId(2)).value
        available <- repo.hasFreeSpots(role).value
        invited <- repo.removeTeamMember(project, UserId(3)).value
        occupied <- sql"SELECT count(*) FROM project_role_places".query[Long].unique.transact(xa)
        history <- sql"""
          SELECT user_id, application_type, application_status_name FROM project_role_applications
          JOIN project_role_applications_statuses_catalog USING (application_status_id)
          ORDER BY user_id, application_status_id
        """.query[(Int, String, String)].to[List].transact(xa)
      yield
        assertEquals(full, Right(false))
        assertEquals(removed, Right(1))
        assertEquals(available, Right(true))
        assertEquals(invited, Right(1))
        assertEquals(occupied, 0L)
        assertEquals(history, List(
          (1, "Application", "Rejected"),
          (2, "Application", "Rejected"),
          (2, "Application", "Approved"),
          (3, "Invitation", "Approved"),
        ))
