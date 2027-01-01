package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import munit.CatsEffectSuite

import java.sql.DriverManager
import java.sql.SQLException
import java.time.Duration
import java.time.Instant

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.*
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus.*
import ru.tpu.project.core.domain.user.UserId

class ApplicationDoobieSpec extends CatsEffectSuite:
  ProjectRoleApplicationType.values.foreach: kind =>
    test(s"$kind records the first decision and waiting time for each student"):
      val url = sys.env.get("TEST_POSTGRES_URL")
      assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
      Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
        val xa = Transactor.fromConnection[IO](connection, None)
        val repo = ApplicationDoobie.impl(xa)
        val role = ProjectRoleId.random
        val project = ProjectId.random
        val setup = sql"""
          CREATE TEMP TABLE active_projects (project_id text);
          INSERT INTO active_projects VALUES ($project);
          CREATE TEMP TABLE project_roles (role_id text, places_count int, project_id text, deleted_at timestamptz);
          INSERT INTO project_roles VALUES ($role, 2, $project, NULL);
          CREATE TEMP TABLE project_role_places (role_id text, user_id int, joined_at timestamptz);
          CREATE TEMP TABLE project_role_applications_statuses_catalog (application_status_id int, application_status_name text);
          INSERT INTO project_role_applications_statuses_catalog VALUES
            (1,'Pending'), (2,'Approved'), (3,'Rejected'), (4,'Closed'), (5,'Cancelled');
          CREATE TEMP TABLE project_role_application_types_catalog (application_type_id int, application_type_name text);
          INSERT INTO project_role_application_types_catalog VALUES (1,'Application'), (2,'Invitation');
          CREATE TEMP TABLE project_role_applications (
            application_id text, role_id text, user_id int, application_status_id int, created_at timestamptz,
            application_type_id int NOT NULL, decided_at timestamptz
          )
        """.update.run
        def decisions =
          sql"""SELECT application_status_name, created_at, decided_at
                FROM project_role_applications JOIN project_role_applications_statuses_catalog USING (application_status_id)
                ORDER BY user_id"""
            .query[(String, Instant, Option[Instant])].to[List].transact(xa)
        val now = Instant.now
        def pending(student: Int, hours: Long) =
          ProjectRoleApplication(ProjectRoleApplicationId.random, UserId(student), role, project,
            now.minusSeconds(hours * 3600), Pending, kind)
        val accepted = pending(1, 2)
        val other = pending(2, 1)
        val rejected = pending(3, 0)
        val cancelled = pending(4, 0)
        val legacy = pending(5, 0).copy(status = Rejected)
        val first = pending(6, 0)
        for
          _ <- setup.transact(xa)
          _ <- repo.create(accepted).value
          _ <- repo.create(other).value
          _ <- repo.create(rejected).value
          _ <- repo.create(cancelled).value
          _ <- repo.create(legacy).value
          _ <- repo.create(first).value
          before <- decisions
          _ <- repo.updateStatus(rejected.applicationID, Rejected).value
          _ <- repo.updateStatus(cancelled.applicationID, Cancelled).value
          _ <- repo.updateStatus(legacy.applicationID, Rejected).value
          partial <- repo.approve(first.applicationID, first.studentID, role).value
          open <- decisions
          // A failure while closing the other pending record must also roll back the seat and approval.
          _ <- sql"""ALTER TABLE project_role_applications ADD CONSTRAINT block_close
                    CHECK (application_status_id <> 4)""".update.run.transact(xa)
          failed <- repo.approve(accepted.applicationID, accepted.studentID, role).value.attempt
          rolledBack <- decisions
          seats <- sql"SELECT user_id FROM project_role_places".query[Int].to[List].transact(xa)
          _ <- sql"ALTER TABLE project_role_applications DROP CONSTRAINT block_close".update.run.transact(xa)
          result <- repo.approve(accepted.applicationID, accepted.studentID, role).value
          after <- decisions
          stale <- repo.updateStatus(other.applicationID, Rejected).value
          retry <- repo.approve(accepted.applicationID, accepted.studentID, role).value
          late <- repo.create(pending(7, 0)).value
          repeated <- decisions
        yield
          assert(before.forall(_._3.isEmpty))
          assertEquals(partial, Right((approved = true, hasFreeSpots = true)))
          assert(open.take(2).forall(d => d._1 == "Pending" && d._3.isEmpty))
          assert(failed.left.exists {
            case e: SQLException => e.getSQLState == "23514"
            case _ => false
          })
          assertEquals(rolledBack, open)
          assertEquals(seats, List(6))
          assertEquals(result, Right((approved = true, hasFreeSpots = false)))
          assertEquals(stale.left.map(_.code), Left("INVALID_STATUS"))
          assertEquals(retry, Right((approved = false, hasFreeSpots = false)))
          assertEquals(late.left.map(_.code), Left("ROLE_FULL"))
          assertEquals(repeated, after)
          assertEquals(after.map(_._1), List("Approved", "Closed", "Rejected", "Cancelled", "Rejected", "Approved"))
          val hours = after.map: (_, created, decided) =>
            decided.map(end => Duration.between(created, end).toHours)
          assertEquals(hours, List(Some(2L), Some(1L), Some(0L), Some(0L), None, Some(0L)))
