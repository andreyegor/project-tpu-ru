package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.circe.jsonb.implicits.*
import doobie.postgres.implicits.*
import io.circe.Json

import java.time.Instant

import ru.tpu.project.core.algebra.repository.project.ProjectDraft
import ru.tpu.project.core.algebra.repository.project.ProjectDraftRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId

object ProjectDraftDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): ProjectDraftRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new ProjectDraftRepository[F]:
      override def get(userId: UserId): EitherT[F, RepositoryError, Option[ProjectDraft]] =
        runDoobie(
          sql"""
            SELECT user_id, data, updated_at
            FROM project_drafts
            WHERE user_id = ${userId.value}
          """.query[ProjectDraft].option
        )

      override def upsert(userId: UserId, data: Json, updatedAt: Instant): EitherT[F, RepositoryError, ProjectDraft] =
        runDoobie(
          sql"""
            INSERT INTO project_drafts (user_id, data, updated_at)
            VALUES (${userId.value}, $data, $updatedAt)
            ON CONFLICT (user_id) DO UPDATE
              SET data = EXCLUDED.data, updated_at = EXCLUDED.updated_at
          """.update.run.as(ProjectDraft(userId, data, updatedAt))
        )

      override def delete(userId: UserId): EitherT[F, RepositoryError, Boolean] =
        runDoobie(
          sql"""
            DELETE FROM project_drafts
            WHERE user_id = ${userId.value}
          """.update.run.map(_ > 0)
        )
