package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.effect.Clock
import cats.effect.Sync
import cats.syntax.all.*
import io.circe.Json

import ru.tpu.project.core.algebra.repository.project.ProjectDraftRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId

trait ProjectDraftService[F[_]]:
  def getMyDraft(userId: UserId): EitherT[F, AppError, ProjectDraftResponse]
  def saveMyDraft(userId: UserId, data: Json): EitherT[F, AppError, Unit]
  def deleteMyDraft(userId: UserId): EitherT[F, AppError, Unit]

object ProjectDraftService:
  def impl[F[_]: Sync](
    draftRepo: ProjectDraftRepository[F]
  ): ProjectDraftService[F] =
    new ProjectDraftService[F]:
      override def getMyDraft(userId: UserId): EitherT[F, AppError, ProjectDraftResponse] =
        for {
          draftOpt <- draftRepo.get(userId).leftWiden[AppError]
          draft <- EitherT.fromOption[F](
            draftOpt,
            RepositoryError.NotFound("DRAFT_NOT_FOUND", "Draft not found"): AppError
          )
        } yield ProjectDraftResponse(draft.data, draft.updatedAt)

      override def saveMyDraft(userId: UserId, data: Json): EitherT[F, AppError, Unit] =
        for {
          now <- EitherT.liftF(Clock[F].realTimeInstant)
          _ <- draftRepo.upsert(userId, data, now).leftWiden[AppError]
        } yield ()

      override def deleteMyDraft(userId: UserId): EitherT[F, AppError, Unit] =
        for {
          deleted <- draftRepo.delete(userId).leftWiden[AppError]
          _ <- EitherT.cond[F](
            deleted,
            (),
            RepositoryError.NotFound("DRAFT_NOT_FOUND", "Draft not found"): AppError
          )
        } yield ()
