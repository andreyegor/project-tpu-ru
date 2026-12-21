package ru.tpu.project.core.algebra.repository.checkpoint

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints

trait CheckpointRepository[F[_]]:
  def create(checkpoints: List[ProjectCheckpoint]): EitherT[F, RepositoryError, ProjectCheckpointId]
  def get(id: ProjectCheckpointId): EitherT[F, RepositoryError, Option[ProjectCheckpoints]]
  def getCurrent: EitherT[F, RepositoryError, Option[ProjectCheckpoints]]
  def findAll(offset: Int, limit: Int): EitherT[F, RepositoryError, FindAllCheckpointsResult]
  def update(id: ProjectCheckpointId, checkpoints: List[ProjectCheckpoint]): EitherT[F, RepositoryError, Int]
  def delete(id: ProjectCheckpointId): EitherT[F, RepositoryError, Int]
