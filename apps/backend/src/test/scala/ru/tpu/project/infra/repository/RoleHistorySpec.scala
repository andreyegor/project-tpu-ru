package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.IO
import cats.effect.unsafe.implicits.global
import doobie.*
import doobie.implicits.*
import doobie.util.transactor.Strategy
import munit.FunSuite
import scala.util.Using

import java.sql.DriverManager
import java.time.Instant

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.proposal.ProposalStatus
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.*
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus.*
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType.*
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.user.UserId

class RoleHistorySpec extends FunSuite:
  private def result[A](op: EitherT[IO, RepositoryError, A]): A =
    op.value.unsafeRunSync().fold(e => fail(e.msg), identity)

  for moderated <- List(false, true) do
    test(s"role removal preserves decisions and closes pending records (moderated=$moderated)"):
      val url = sys.env.get("TPU_TEST_JDBC_URL")
      assume(url.isDefined, "Requires local PostgreSQL after make seed")
      Using.resource(DriverManager.getConnection(url.get)) { connection =>
        connection.setAutoCommit(false)
        try
          // All repositories share one test transaction, including reads of uncommitted changes.
          val xa = Transactor.fromConnection[IO](connection, None).copy(strategy0 = Strategy.void)
          checkRemoval(xa, moderated)
        finally connection.rollback()
      }

  private def checkRemoval(xa: Transactor[IO], moderated: Boolean): Unit =
    val projects = ProjectDoobie.impl[IO](xa)
    val apps = ApplicationDoobie.impl[IO](xa)
    val project = sql"""
      SELECT project_id FROM project_roles r
      WHERE deleted_at IS NULL AND NOT EXISTS (
        SELECT 1 FROM project_update_proposals p WHERE p.project_id = r.project_id AND p.status = 'Pending'
      ) ORDER BY project_id LIMIT 1
    """.query[ProjectId].unique.transact(xa).unsafeRunSync()
    val role = ProjectRoleId.random
    val other = ProjectRoleId.random
    for id <- List(role, other) do
      sql"""
        INSERT INTO project_roles (role_id, project_id, places_count, min_places_count, role_type_id)
        SELECT $id, $project, 2, 1, role_type_id FROM project_role_types_catalog LIMIT 1
      """.update.run.map(n => assertEquals(n, 1)).transact(xa).unsafeRunSync()

    val student = UserId(2)
    val date = Instant.parse("2026-01-02T03:04:05Z")
    val pending = ProjectRoleApplication(ProjectRoleApplicationId.random, student, role, project, date, Pending, Application)
    val rejected = pending.copy(applicationID = ProjectRoleApplicationId.random, status = Rejected)
    val invite = pending.copy(applicationID = ProjectRoleApplicationId.random, applicationType = Invitation)
    val neighbor = pending.copy(applicationID = ProjectRoleApplicationId.random, roleID = other)
    List(pending, rejected, invite, neighbor).foreach(a => result(apps.create(a)))
    val before = result(apps.countPendingApplications(student))
    val patch = DtoProjectUpdate(None, None, None, None, None, Some(Set(role)), None, None, None, None, None, None, None)
    if moderated then
      val proposal = ProposalId.random
      sql"""
        INSERT INTO project_update_proposals (proposal_id, project_id, author_id, patch_data)
        VALUES (${proposal.value}, $project, 1, '{}'::jsonb)
      """.update.run.map(n => assertEquals(n, 1)).transact(xa).unsafeRunSync()
      result(ProjectProposalDoobie.impl[IO](xa).applyReview(
        proposal, ProposalStatus.Approved, UserId(1), None, date, Some(project -> patch)
      ))
    else result(projects.updateProjectAggregated(project, patch))

    val roles = result(projects.find(project)).get.roles.map(_.roleId)
    assert(roles.contains(other) && !roles.contains(role))
    assertEquals(result(apps.countPendingApplications(student)), before - 1)
    assert(apps.approve(invite.applicationID, student, role).value.unsafeRunSync().isLeft)
    assert(apps.create(pending.copy(applicationID = ProjectRoleApplicationId.random)).value.unsafeRunSync().isLeft)
    for expected <- List(rejected, pending.copy(status = Closed), invite.copy(status = Closed), neighbor) do
      assertEquals(result(apps.findById(expected.applicationID)), Some(expected))

    assert(result(apps.approve(neighbor.applicationID, student, other)).approved)
    val occupied = patch.copy(roleIdsToDelete = Some(Set(other)))
    assertEquals(projects.updateProjectAggregated(project, occupied).value.unsafeRunSync().left.map(_.code), Left("ROLES_OCCUPIED"))
