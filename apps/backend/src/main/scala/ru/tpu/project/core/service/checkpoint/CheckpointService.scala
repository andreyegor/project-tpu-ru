package ru.tpu.project.core.service.checkpoint

import cats.data.EitherT
import cats.effect.Sync
import cats.syntax.all.*

import ru.tpu.project.core.algebra.repository.checkpoint.CheckpointRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

trait CheckpointService[F[_]]:
  def create(userId: UserId, checkpoints: List[ProjectCheckpoint]): EitherT[F, AppError, CreateCheckpointResponse]
  def get(id: ProjectCheckpointId): EitherT[F, AppError, ProjectCheckpoints]
  def getCurrent: EitherT[F, AppError, ProjectCheckpoints]
  def findAll(userId: UserId, offset: Int, limit: Int): EitherT[F, AppError, CheckpointListResponse]
  def update(userId: UserId, id: ProjectCheckpointId, checkpoints: List[ProjectCheckpoint]): EitherT[F, AppError, Int]
  def delete(userId: UserId, id: ProjectCheckpointId): EitherT[F, AppError, Int]

object CheckpointService:
  def impl[F[_]: Sync](
    checkpointRepo: CheckpointRepository[F],
    checkCapabilities: CheckCapabilities[F]
  ): CheckpointService[F] =
    new CheckpointService[F]:

      override def create(userId: UserId, checkpoints: List[ProjectCheckpoint]): EitherT[F, AppError, CreateCheckpointResponse] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditCheckpoints))
          result <- checkpointRepo.create(checkpoints).leftWiden[AppError]
        } yield CreateCheckpointResponse(result)

      override def get(id: ProjectCheckpointId): EitherT[F, AppError, ProjectCheckpoints] =
        for {
          checkpointOpt <- checkpointRepo.get(id).leftWiden[AppError]
          checkpoint <- EitherT.fromOption[F](
            checkpointOpt,
            RepositoryError.NotFound("CHECKPOINT_NOT_FOUND", s"Checkpoint $id not found"): AppError
          )
        } yield checkpoint

      override def getCurrent: EitherT[F, AppError, ProjectCheckpoints] =
        for {
          checkpointOpt <- checkpointRepo.getCurrent.leftWiden[AppError]
          checkpoint <- EitherT.fromOption[F](
            checkpointOpt,
            RepositoryError.NotFound("CHECKPOINT_NOT_FOUND", "Current checkpoint not found"): AppError
          )
        } yield checkpoint

      override def findAll(userId: UserId, offset: Int, limit: Int): EitherT[F, AppError, CheckpointListResponse] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditCheckpoints))
          result <- checkpointRepo.findAll(offset, limit).leftWiden[AppError]
        } yield
          CheckpointListResponse(
            checkpoints = result.checkpoints,
            total = result.total,
            offset = result.offset,
            limit = result.limit
          )

      override def update(userId: UserId, id: ProjectCheckpointId, checkpoints: List[ProjectCheckpoint]): EitherT[F, AppError, Int] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditCheckpoints))
          result <- checkpointRepo.update(id, checkpoints).leftWiden[AppError]
        } yield result

      override def delete(userId: UserId, id: ProjectCheckpointId): EitherT[F, AppError, Int] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditCheckpoints))
          result <- checkpointRepo.delete(id).leftWiden[AppError]
        } yield result
