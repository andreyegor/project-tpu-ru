package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.like.LikeRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId

object LikeDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): LikeRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new LikeRepository[F]:
      override def like(projectId: ProjectId, userId: UserId, likedAt: Instant): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            INSERT INTO project_likes (project_id, user_id, liked_at)
            VALUES (${projectId.value}, ${userId.value}, ${likedAt})
            ON CONFLICT (project_id, user_id) DO NOTHING
          """.update.run.void
        )

      override def unlike(projectId: ProjectId, userId: UserId): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            DELETE FROM project_likes l
            USING (SELECT project_id FROM active_projects WHERE project_id = ${projectId.value} FOR SHARE) p
            WHERE l.project_id = p.project_id AND l.user_id = ${userId.value}
          """.update.run.void
        )

      override def likedProjectIds(userId: UserId, projectIds: List[ProjectId]): EitherT[F, RepositoryError, Set[ProjectId]] =
        if projectIds.isEmpty then EitherT.pure(Set.empty[ProjectId])
        else
          val idStrs = NonEmptyList.fromListUnsafe(projectIds.map(_.value))
          runDoobie(
            (fr"SELECT project_id FROM project_likes JOIN active_projects USING (project_id) WHERE user_id = ${userId.value} AND" ++
              Fragments.in(fr"project_id", idStrs))
              .query[String]
              .to[List]
              .map(_.map(ProjectId.unsafe).toSet)
          )

      override def findAllLikedIds(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)] =
        val query: ConnectionIO[(List[ProjectId], Long)] = for {
          total <- sql"SELECT COUNT(*) FROM project_likes JOIN active_projects USING (project_id) WHERE user_id = ${userId.value}"
            .query[Long].unique
          ids <- sql"""
            SELECT project_id FROM project_likes JOIN active_projects USING (project_id)
            WHERE user_id = ${userId.value}
            ORDER BY liked_at DESC
            LIMIT $limit OFFSET $offset
          """.query[String].to[List].map(_.map(ProjectId.unsafe))
        } yield (ids, total)
        runDoobie(query)
