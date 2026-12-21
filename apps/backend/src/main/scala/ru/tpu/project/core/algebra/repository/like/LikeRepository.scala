package ru.tpu.project.core.algebra.repository.like

import cats.data.EitherT

import java.time.Instant

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId

trait LikeRepository[F[_]]:
  def like(projectId: ProjectId, userId: UserId, likedAt: Instant): EitherT[F, RepositoryError, Unit]
  def unlike(projectId: ProjectId, userId: UserId): EitherT[F, RepositoryError, Unit]
  def likedProjectIds(userId: UserId, projectIds: List[ProjectId]): EitherT[F, RepositoryError, Set[ProjectId]]
  def findAllLikedIds(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)]
