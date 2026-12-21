package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.project.ProjectOverrideRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.ProjectOverride

object ProjectOverrideDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): ProjectOverrideRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new ProjectOverrideRepository[F]:

      override def saveOverride(overrideObj: ProjectOverride): EitherT[F, RepositoryError, Unit] =
        val update = sql"""
          INSERT INTO project_overrides (project_id, allowed_until, created_at, admin_id)
          VALUES (${overrideObj.projectId}, ${overrideObj.allowedUntil}, ${overrideObj.createdAt}, ${overrideObj.adminId})
          ON CONFLICT (project_id) DO UPDATE SET
            allowed_until = EXCLUDED.allowed_until,
            created_at = EXCLUDED.created_at,
            admin_id = EXCLUDED.admin_id
        """.update.run

        runDoobie(update.void)

      override def isOverrideActive(projectId: ProjectId, now: Instant): EitherT[F, RepositoryError, Boolean] =
        val query = sql"""
          SELECT EXISTS (
            SELECT 1
            FROM project_overrides
            WHERE project_id = $projectId AND allowed_until > $now
          )
        """.query[Boolean].unique

        runDoobie(query)
