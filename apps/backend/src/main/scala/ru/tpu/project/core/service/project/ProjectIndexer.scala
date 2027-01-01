package ru.tpu.project.core.service.project

import cats.Monad
import cats.data.EitherT
import cats.syntax.all.*

import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId

private[core] object ProjectIndexer:
  def index[F[_]: Monad](
    repo: ProjectRepository[F],
    search: ProjectSearchClient[F],
    project: Project
  ): EitherT[F, AppError, Unit] =
    search.index(project).leftWiden[AppError].flatMap(_ => removeArchived(repo, search, List(project.id)))

  def indexMany[F[_]: Monad](
    repo: ProjectRepository[F],
    search: ProjectSearchClient[F],
    projects: List[Project],
    vectors: Map[ProjectId, Array[Double]]
  ): EitherT[F, AppError, Unit] =
    if projects.isEmpty then EitherT.pure(())
    else search.indexMany(projects, vectors).leftWiden[AppError].flatMap(_ => removeArchived(repo, search, projects.map(_.id)))

  // A concurrent delete may have reached Meilisearch before this older snapshot.
  // Recheck only the submitted IDs after the write has been accepted.
  private def removeArchived[F[_]: Monad](
    repo: ProjectRepository[F],
    search: ProjectSearchClient[F],
    ids: List[ProjectId]
  ): EitherT[F, AppError, Unit] =
    repo.findActiveIds(ids).leftWiden[AppError].flatMap { active =>
      ids.filterNot(active).traverse_(id => search.delete(id).leftWiden[AppError])
    }
