package ru.tpu.project.core.algebra.repository.project

import cats.data.EitherT
import io.circe.Json

import java.time.Instant

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId

final case class ProjectDraft(
  userId: UserId,
  data: Json,
  updatedAt: Instant
)

trait ProjectDraftRepository[F[_]]:
  def get(userId: UserId): EitherT[F, RepositoryError, Option[ProjectDraft]]
  def upsert(userId: UserId, data: Json, updatedAt: Instant): EitherT[F, RepositoryError, ProjectDraft]
  def delete(userId: UserId): EitherT[F, RepositoryError, Boolean]
