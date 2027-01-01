package ru.tpu.project.core.job

import cats.effect.Async
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.service.project.ProjectIndexer

object SyncProjectSearchJob:
  private val BatchSize = 100

  private def combineVectors(tags: Option[Array[Double]], text: Option[Array[Double]]): Option[Array[Double]] =
    (tags, text) match
      case (Some(t), Some(tx)) => Some(t.zip(tx).map((a, b) => (a + b) / 2))
      case (Some(t), None) => Some(t)
      case (None, Some(tx)) => Some(tx)
      case (None, None) => None

  def run[F[_]: Async](
    projectRepo: ProjectRepository[F],
    searchClient: ProjectSearchClient[F]
  )(using logger: Logger[F]
  ): F[Unit] =
    val sync = for {
      dbIds <- projectRepo.findAllIds().leftWiden[AppError]
      searchIds <- searchClient.getAllIds.leftWiden[AppError]
      dbIdSet = dbIds.toSet
      orphanIds = searchIds.filterNot(dbIdSet.contains)

      _ <- dbIds.grouped(BatchSize).toList.traverse_ { batch =>
        for {
          projects <- projectRepo.findMany(batch).leftWiden[AppError]
          vectorRows <- projectRepo.findVectors(batch).leftWiden[AppError]
          vectors = vectorRows.flatMap { row =>
            combineVectors(row.tagsVector, row.textVector)
              .map(row.projectId -> _)
          }.toMap
          _ <- ProjectIndexer.indexMany(projectRepo, searchClient, projects, vectors)
        } yield ()
      }

      _ <- orphanIds.traverse_(id => searchClient.delete(id).leftWiden[AppError])
    } yield (dbIds.size, orphanIds.size)

    sync.value.flatMap:
      case Right((indexed, removed)) =>
        logger.info(s"SyncProjectSearchJob: indexed $indexed projects, removed $removed orphans")
      case Left(error) =>
        logger.error(s"SyncProjectSearchJob failed: ${error.code} ${error.msg}")
