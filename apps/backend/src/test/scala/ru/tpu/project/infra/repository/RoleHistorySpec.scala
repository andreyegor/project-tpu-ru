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
import ru.tpu.project.core.domain.score.TransactionId
import ru.tpu.project.core.domain.user.UserId

class RoleHistorySpec extends FunSuite:
  private def result[A](op: EitherT[IO, RepositoryError, A]): A =
    op.value.unsafeRunSync().fold(e => fail(e.msg), identity)

  for moderated <- List(false, true) do
    test(s"role removal preserves decisions and closes pending records (moderated=$moderated)"):
      val url = sys.env.get("TEST_POSTGRES_URL")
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
      SELECT project_id FROM project_roles r JOIN active_projects USING (project_id)
      WHERE r.deleted_at IS NULL AND NOT EXISTS (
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
    val patch = DtoProjectUpdate(
      customer = None, title = None, description = None, prdMeta = None,
      rolesToInsert = None, rolesToUpdate = None, roleIdsToDelete = Some(Set(role)),
      primaryTagId = None, tagsToInsert = None, tagsToDelete = None,
      repository = None, taskTracker = None, otherPlatforms = None, customCheckpoints = None
    )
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

    val recorded = sql"""
      SELECT count(*) FILTER (WHERE decided_at IS NOT NULL),
             count(*) FILTER (WHERE application_id = ${rejected.applicationID} AND decided_at IS NULL)
      FROM project_role_applications WHERE role_id = $role
    """.query[(Long, Long)].unique.transact(xa).unsafeRunSync()
    assertEquals(recorded, (2L, 1L))
    val removed = sql"""
      SELECT h.valid_to = r.deleted_at,
             EXISTS (SELECT 1 FROM project_role_plan_at(r.project_id, h.valid_from) x WHERE x.role_id = r.role_id),
             NOT EXISTS (SELECT 1 FROM project_role_plan_at(r.project_id, h.valid_to) x WHERE x.role_id = r.role_id)
      FROM project_roles r JOIN project_role_history h USING (role_id)
      WHERE r.role_id = $role
    """.query[(Boolean, Boolean, Boolean)].unique.transact(xa).unsafeRunSync()
    assertEquals(removed, (true, true, true))

    // Exercise the real wallet constraints. A physical delete would lose the
    // hours and fail to preserve the project reference in the transaction.
    val sprint = "209901_S1"
    val transaction = TransactionId.random.value
    val prepare =
      for
        _ <- sql"INSERT INTO sprints VALUES ($sprint, DATE '2099-01-01', DATE '2099-01-15')".update.run
        _ <- sql"INSERT INTO sprint_student_hours VALUES ($sprint, $project, $student, 1, 4)".update.run
        _ <- sql"""
        INSERT INTO student_score_balances (student_id, store_currency) VALUES ($student, 4)
        ON CONFLICT (student_id) DO UPDATE SET store_currency = student_score_balances.store_currency + 4
      """.update.run
        _ <- sql"""
        INSERT INTO score_transactions (id, student_id, amount, is_credit, tx_type, sprint_id, project_id, week_number)
        VALUES ($transaction, $student, 4, true, 'EarnedFromSprint', $sprint, $project, 1)
      """.update.run
      yield ()
    prepare.transact(xa).unsafeRunSync()
    def wallet = sql"""
      SELECT b.current_discipline_score, b.store_currency, h.hours_worked, tx.amount
      FROM score_transactions tx JOIN student_score_balances b USING (student_id)
      JOIN sprint_student_hours h USING (student_id, project_id, sprint_id, week_number)
      WHERE tx.id = $transaction AND tx.project_id = $project
    """.query[(Int, Int, Int, Int)].unique.transact(xa).unsafeRunSync()
    val balance = wallet
    assertEquals(result(projects.findActiveIds(List(project))), Set(project))
    result(projects.delete(project))
    assertEquals(projects.delete(project).value.unsafeRunSync().left.map(_.code), Left("PROJECT_NOT_FOUND"))
    assertEquals(result(projects.find(project)), None)
    assertEquals(result(projects.findActiveIds(List(project))), Set.empty[ProjectId])
    assertEquals(result(projects.findTeam(project)), Nil)
    assertEquals(result(apps.findById(neighbor.applicationID)), None)
    assertEquals(wallet, balance)
    val archived = sql"""
      SELECT t.left_at = p.deleted_at AND t.exit_event_id IS NULL,
             h.valid_to = p.deleted_at,
             (SELECT count(*) FROM project_role_applications a WHERE a.role_id IN ($role, $other)),
             NOT EXISTS (SELECT 1 FROM project_role_plan_at(p.project_id, p.deleted_at))
      FROM projects p JOIN project_team_periods t USING (project_id)
      JOIN project_role_places s USING (role_id, user_id)
      JOIN project_role_history h USING (project_id, role_id)
      WHERE p.project_id = $project AND t.role_id = $other AND t.user_id = $student
    """.query[(Boolean, Boolean, Long, Boolean)].unique.transact(xa).unsafeRunSync()
    assertEquals(archived, (true, true, 4L, true))
