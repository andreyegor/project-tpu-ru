package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import doobie.util.fragment.Fragment

import java.time.Instant

import ru.tpu.project.core.algebra.repository.application.ApplicationRepository
import ru.tpu.project.core.algebra.repository.application.FindUserApplicationsResult
import ru.tpu.project.core.algebra.repository.application.PendingRoleApplications
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.UserId

object ApplicationDoobie:
  // Project edits and archiving lock the parent before touching roles and decisions.
  private def lockRoleProject(roleId: ProjectRoleId): ConnectionIO[Unit] =
    sql"""
      SELECT 1 FROM active_projects
      WHERE project_id = (SELECT project_id FROM project_roles WHERE role_id = $roleId)
      FOR SHARE
    """.query[Int].option.flatMap(_.liftTo[ConnectionIO](RepositoryError.NotFound("ROLE_NOT_FOUND", "Role not found"))).void

  // Run after acquiring the role lock so a concurrent approval is visible in a fresh snapshot.
  private def hasFreePlaces(roleId: ProjectRoleId): ConnectionIO[Boolean] =
    sql"""
      SELECT r.places_count > (SELECT COUNT(*) FROM project_role_places p WHERE p.role_id = r.role_id)
      FROM project_roles r WHERE r.role_id = $roleId
    """.query[Boolean].unique

  def closePendingForRoleTx(roleId: ProjectRoleId): ConnectionIO[Unit] =
    sql"""
      UPDATE project_role_applications
      SET application_status_id = (
        SELECT application_status_id FROM project_role_applications_statuses_catalog
        WHERE application_status_name = ${ProjectRoleApplicationStatus.Closed.name}
      ), decided_at = statement_timestamp()
      WHERE role_id = $roleId
        AND application_status_id = (
          SELECT application_status_id FROM project_role_applications_statuses_catalog
          WHERE application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
        )
    """.update.run.void

  def impl[F[_]: Async](xa: Transactor[F]): ApplicationRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new ApplicationRepository[F]:

      override def create(application: ProjectRoleApplication): EitherT[F, RepositoryError, Unit] =
        val transaction =
          for
            _ <- lockRoleProject(application.roleID)
            _ <- sql"""
            SELECT 1 FROM project_roles
            WHERE role_id = ${application.roleID} AND project_id = ${application.projectID}
              AND deleted_at IS NULL
            FOR SHARE
          """.query[Int].option.flatMap(_.liftTo[ConnectionIO](RepositoryError.NotFound("ROLE_NOT_FOUND", "Role not found")))
            available <- hasFreePlaces(application.roleID)
            _ <- FC.raiseError[Unit](RepositoryError.Conflict("ROLE_FULL", "No free spots available on this role")).unlessA(available)
            _ <- sql"""
            INSERT INTO project_role_applications
              (application_id, role_id, user_id, application_status_id, created_at, application_type_id)
            VALUES (
              ${application.applicationID},
              ${application.roleID},
              ${application.studentID},
              (SELECT application_status_id FROM project_role_applications_statuses_catalog
               WHERE application_status_name = ${application.status.name}),
              ${application.createdAt},
              (SELECT application_type_id FROM project_role_application_types_catalog
               WHERE application_type_name = ${application.applicationType.name})
            )
          """.update.run
          yield ()
        runDoobie(transaction)

      override def findById(id: ProjectRoleApplicationId): EitherT[F, RepositoryError, Option[ProjectRoleApplication]] =
        val query =
          sql"""
            SELECT a.application_id, a.role_id, pr.project_id, a.user_id,
                   s.application_status_name, a.created_at, t.application_type_name
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            JOIN project_role_application_types_catalog t
              ON a.application_type_id = t.application_type_id
            JOIN project_roles pr ON a.role_id = pr.role_id
            WHERE a.application_id = $id
          """.query[(ProjectRoleApplicationId, ProjectRoleId, ProjectId, UserId, ProjectRoleApplicationStatus, Instant, ProjectRoleApplicationType)]
            .map { case (appId, roleId, projectId, userId, status, createdAt, appType) =>
              ProjectRoleApplication(
                applicationID = appId,
                studentID = userId,
                roleID = roleId,
                projectID = projectId,
                createdAt = createdAt,
                status = status,
                applicationType = appType,
              )
            }
            .option
        runDoobie(query)

      override def updateStatus(
        id: ProjectRoleApplicationId,
        status: ProjectRoleApplicationStatus
      ): EitherT[F, RepositoryError, Unit] =
        val lockProject = sql"SELECT role_id FROM project_role_applications WHERE application_id = $id"
          .query[ProjectRoleId].option
          .flatMap(_.liftTo[ConnectionIO](RepositoryError.NotFound("APPLICATION_NOT_FOUND", "Application not found")))
          .flatMap(lockRoleProject)
        val query =
          sql"""
            UPDATE project_role_applications
            SET application_status_id = (
              SELECT application_status_id FROM project_role_applications_statuses_catalog
              WHERE application_status_name = ${status.name}
            ), decided_at = statement_timestamp()
            WHERE application_id = $id
              AND application_status_id = (
                SELECT application_status_id FROM project_role_applications_statuses_catalog
                WHERE application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
              )
          """.update.run
        runDoobie(lockProject *> query).subflatMap(n => Either.cond(n == 1, (), RepositoryError.Conflict("INVALID_STATUS", "Application is no longer pending")))

      override def approve(
        applicationId: ProjectRoleApplicationId,
        studentId: UserId,
        roleId: ProjectRoleId
      ): EitherT[F, RepositoryError, (approved: Boolean, hasFreeSpots: Boolean)] =
        val transaction: ConnectionIO[(approved: Boolean, hasFreeSpots: Boolean)] = for {
          _ <- lockRoleProject(roleId)
          _ <- sql"SELECT 1 FROM project_roles WHERE role_id = $roleId AND deleted_at IS NULL FOR UPDATE"
            .query[Int].option.flatMap(_.liftTo[ConnectionIO](RepositoryError.NotFound("ROLE_NOT_FOUND", "Role not found")))
          hasSpots <- hasFreePlaces(roleId)
          result <-
            if !hasSpots then FC.pure((approved = false, hasFreeSpots = false))
            else
              for {
                _ <-
                  sql"""
                    UPDATE project_role_applications
                    SET application_status_id = (
                      SELECT application_status_id FROM project_role_applications_statuses_catalog
                      WHERE application_status_name = ${ProjectRoleApplicationStatus.Approved.name}
                    ), decided_at = statement_timestamp()
                    WHERE application_id = $applicationId AND role_id = $roleId AND user_id = $studentId
                      AND application_status_id = (
                        SELECT application_status_id FROM project_role_applications_statuses_catalog
                        WHERE application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
                      )
                    RETURNING 1
                  """.query[Int].option.flatMap(
                    _.liftTo[ConnectionIO](RepositoryError.Conflict("INVALID_STATUS", "Application is no longer pending"))
                  )
                _ <-
                  sql"""
                    INSERT INTO project_role_places (role_id, user_id, joined_at)
                    VALUES ($roleId, $studentId, clock_timestamp())
                  """.update.run.void
                hasFreeSpots <- hasFreePlaces(roleId)
                _ <- closePendingForRoleTx(roleId).unlessA(hasFreeSpots)
              } yield (approved = true, hasFreeSpots = hasFreeSpots)
        } yield result
        runDoobie(transaction)

      private def mapApplication(
        appId: ProjectRoleApplicationId,
        roleId: ProjectRoleId,
        projectId: ProjectId,
        uid: UserId,
        status: ProjectRoleApplicationStatus,
        createdAt: Instant,
        appType: ProjectRoleApplicationType,
      ) =
        ProjectRoleApplication(
          applicationID = appId,
          studentID = uid,
          roleID = roleId,
          projectID = projectId,
          createdAt = createdAt,
          status = status,
          applicationType = appType,
        )

      private def statusFilter(status: Option[ProjectRoleApplicationStatus]): Fragment =
        status.fold(Fragment.empty)(s =>
          fr"AND s.application_status_name = ${s.name}"
        )

      private def projectFilter(projectId: Option[ProjectId]): Fragment =
        projectId.fold(Fragment.empty)(pid =>
          fr"AND a.role_id IN (SELECT role_id FROM project_roles WHERE project_id = $pid)"
        )

      private def typeFilter(applicationType: Option[ProjectRoleApplicationType]): Fragment =
        applicationType.fold(Fragment.empty)(t =>
          fr"AND t.application_type_name = ${t.name}"
        )

      override def findAsStudent(
        userId: UserId,
        applicationType: Option[ProjectRoleApplicationType],
        status: Option[ProjectRoleApplicationStatus],
        projectId: Option[ProjectId],
        offset: Int,
        limit: Int
      ): EitherT[F, RepositoryError, FindUserApplicationsResult] =
        val tf = typeFilter(applicationType)
        val sf = statusFilter(status)
        val pf = projectFilter(projectId)
        val query: ConnectionIO[FindUserApplicationsResult] = for {
          total <- (fr"""
            SELECT COUNT(*)
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            JOIN project_role_application_types_catalog t
              ON a.application_type_id = t.application_type_id
            WHERE a.user_id = $userId
          """ ++ tf ++ sf ++ pf).query[Long].unique

          applications <- (fr"""
            SELECT a.application_id, a.role_id, pr.project_id, a.user_id,
                   s.application_status_name, a.created_at, t.application_type_name
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            JOIN project_role_application_types_catalog t
              ON a.application_type_id = t.application_type_id
            JOIN project_roles pr ON a.role_id = pr.role_id
            WHERE a.user_id = $userId
          """ ++ tf ++ sf ++ pf ++ fr"ORDER BY a.created_at DESC LIMIT $limit OFFSET $offset")
            .query[(ProjectRoleApplicationId, ProjectRoleId, ProjectId, UserId, ProjectRoleApplicationStatus, Instant, ProjectRoleApplicationType)]
            .map(mapApplication.tupled)
            .to[List]
        } yield FindUserApplicationsResult(applications, total, offset, limit)

        runDoobie(query)

      override def findProjectIdsByApplicant(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)] =
        val query: ConnectionIO[(List[ProjectId], Long)] = for {
          total <- sql"""
            SELECT COUNT(DISTINCT pr.project_id)
            FROM active_project_applications a
            JOIN project_roles pr ON a.role_id = pr.role_id
            WHERE a.user_id = ${userId.value}
          """.query[Long].unique
          ids <- sql"""
            SELECT pr.project_id
            FROM active_project_applications a
            JOIN project_roles pr ON a.role_id = pr.role_id
            WHERE a.user_id = ${userId.value}
            GROUP BY pr.project_id
            ORDER BY MAX(a.created_at) DESC
            LIMIT $limit OFFSET $offset
          """.query[String].to[List].map(_.map(ProjectId.unsafe))
        } yield (ids, total)
        runDoobie(query)

      override def isAcceptedInOtherProject(userId: UserId, excludeProjectId: ProjectId): EitherT[F, RepositoryError, Boolean] =
        val query =
          sql"""
            SELECT EXISTS (
              SELECT 1 FROM project_role_places prp
              JOIN project_roles pr ON prp.role_id = pr.role_id
              JOIN active_projects p ON pr.project_id = p.project_id
              JOIN project_statuses_catalog sc ON p.status_id = sc.status_id
              WHERE prp.user_id = $userId
                AND pr.project_id != $excludeProjectId
                AND sc.status_name NOT IN (${ProjectStatus.Completed.toString}, ${ProjectStatus.NotImplemented.toString})
            )
          """.query[Boolean].unique
        runDoobie(query)

      override def countPendingApplications(userId: UserId): EitherT[F, RepositoryError, Int] =
        val query =
          sql"""
            SELECT COUNT(*)
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            WHERE a.user_id = $userId
              AND s.application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
              AND a.application_type_id = (
                SELECT application_type_id FROM project_role_application_types_catalog
                WHERE application_type_name = ${ProjectRoleApplicationType.Application.name}
              )
          """.query[Int].unique
        runDoobie(query)

      override def findAllAppliedProjectIds(userId: UserId): EitherT[F, RepositoryError, List[ProjectId]] =
        val query = sql"""
          SELECT pr.project_id
          FROM active_project_applications a
          JOIN project_roles pr ON a.role_id = pr.role_id
          WHERE a.user_id = ${userId.value}
          GROUP BY pr.project_id
        """.query[String].to[List].map(_.map(ProjectId.unsafe))
        runDoobie(query)

      override def pendingByRole(
        projectId: ProjectId,
        callerId: Option[UserId]
      ): EitherT[F, RepositoryError, Map[ProjectRoleId, PendingRoleApplications]] =
        val application = ProjectRoleApplicationType.Application.name
        val invitation = ProjectRoleApplicationType.Invitation.name
        val query = sql"""
          SELECT a.role_id,
                 COUNT(*) FILTER (WHERE t.application_type_name = $application),
                 COUNT(*) FILTER (WHERE t.application_type_name = $application AND a.user_id = $callerId) > 0,
                 COUNT(*) FILTER (WHERE t.application_type_name = $invitation AND a.user_id = $callerId) > 0
          FROM active_project_applications a
          JOIN project_roles pr ON a.role_id = pr.role_id
          JOIN project_role_applications_statuses_catalog s ON s.application_status_id = a.application_status_id
          JOIN project_role_application_types_catalog t ON t.application_type_id = a.application_type_id
          WHERE pr.project_id = ${projectId.value}
            AND s.application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
          GROUP BY a.role_id
        """.query[(String, PendingRoleApplications)].to[List].map(_.map { case (id, pending) =>
          ProjectRoleId.unsafe(id) -> pending
        }.toMap)
        runDoobie(query)

      override def findAsOwner(
        ownerId: UserId,
        applicationType: Option[ProjectRoleApplicationType],
        status: Option[ProjectRoleApplicationStatus],
        projectId: Option[ProjectId],
        offset: Int,
        limit: Int
      ): EitherT[F, RepositoryError, FindUserApplicationsResult] =
        val tf = typeFilter(applicationType)
        val sf = statusFilter(status)
        val pf = projectFilter(projectId)
        val query: ConnectionIO[FindUserApplicationsResult] = for {
          total <- (fr"""
            SELECT COUNT(*)
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            JOIN project_role_application_types_catalog t
              ON a.application_type_id = t.application_type_id
            JOIN project_roles pr ON a.role_id = pr.role_id
            JOIN active_projects p ON pr.project_id = p.project_id
            WHERE p.owner_id = $ownerId
          """ ++ tf ++ sf ++ pf).query[Long].unique

          applications <- (fr"""
            SELECT a.application_id, a.role_id, pr.project_id, a.user_id,
                   s.application_status_name, a.created_at, t.application_type_name
            FROM active_project_applications a
            JOIN project_role_applications_statuses_catalog s
              ON a.application_status_id = s.application_status_id
            JOIN project_role_application_types_catalog t
              ON a.application_type_id = t.application_type_id
            JOIN project_roles pr ON a.role_id = pr.role_id
            JOIN active_projects p ON pr.project_id = p.project_id
            WHERE p.owner_id = $ownerId
          """ ++ tf ++ sf ++ pf ++ fr"ORDER BY a.created_at DESC LIMIT $limit OFFSET $offset")
            .query[(ProjectRoleApplicationId, ProjectRoleId, ProjectId, UserId, ProjectRoleApplicationStatus, Instant, ProjectRoleApplicationType)]
            .map(mapApplication.tupled)
            .to[List]
        } yield FindUserApplicationsResult(applications, total, offset, limit)

        runDoobie(query)
