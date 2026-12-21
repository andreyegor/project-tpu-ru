package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.LocalDate

import ru.tpu.project.core.algebra.repository.checkpoint.CheckpointRepository
import ru.tpu.project.core.algebra.repository.checkpoint.FindAllCheckpointsResult
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.infra.repository.RunDoobie

object CheckpointDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): CheckpointRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new CheckpointRepository[F]:

      private def overlapsExisting(
        checkpoints: List[ProjectCheckpoint],
        excludedId: Option[ProjectCheckpointId] = None
      ): ConnectionIO[Boolean] =
        checkpoints.map(_.deadline) match
          case Nil => false.pure[ConnectionIO]
          case deadlines =>
            val start = deadlines.min
            val end = deadlines.max
            val excluded = excludedId.fold(Fragment.empty)(id => fr"AND checkpoints_id <> ${id.value}")
            (fr"""
              SELECT EXISTS (
                SELECT 1
                FROM checkpoint_items
                WHERE TRUE
            """ ++ excluded ++ fr"""
                GROUP BY checkpoints_id
                HAVING daterange(MIN(deadline), MAX(deadline), '[]') && daterange($start, $end, '[]')
              )
            """).query[Boolean].unique

      private val overlapError = RepositoryError.Conflict(
        "CHECKPOINT_OVERLAP",
        "Checkpoint date range overlaps an existing checkpoint"
      )

      override def create(checkpoints: List[ProjectCheckpoint]): EitherT[F, RepositoryError, ProjectCheckpointId] =
        val checkpointId = ProjectCheckpointId.random

        val transaction: ConnectionIO[Either[RepositoryError, ProjectCheckpointId]] = for {
          _ <- sql"SELECT pg_advisory_xact_lock(hashtext('checkpoint_periods'))".query[Unit].unique
          overlaps <- overlapsExisting(checkpoints)
          result <-
            if overlaps then overlapError.asLeft[ProjectCheckpointId].pure[ConnectionIO]
            else
              for {
                _ <- sql"INSERT INTO checkpoints (checkpoints_id) VALUES (${checkpointId.value})".update.run
                _ <- checkpoints.traverse { checkpoint =>
                  sql"""
                          INSERT INTO checkpoint_items (checkpoints_id, title, deadline)
                          VALUES (${checkpointId.value}, ${checkpoint.title.value}, ${checkpoint.deadline})
                        """.update.run
                }
              } yield checkpointId.asRight[RepositoryError]
        } yield result

        runDoobie(transaction).subflatMap(identity)

      override def get(id: ProjectCheckpointId): EitherT[F, RepositoryError, Option[ProjectCheckpoints]] =
        val query: ConnectionIO[Option[ProjectCheckpoints]] = for {
          rows <- sql"""
                    SELECT ci.title, ci.deadline
                    FROM checkpoints c
                    LEFT JOIN checkpoint_items ci ON c.checkpoints_id = ci.checkpoints_id
                    WHERE c.checkpoints_id = ${id.value}
                    ORDER BY ci.deadline ASC
                  """.query[(Option[String], Option[LocalDate])].to[List]

          result = if (rows.isEmpty) None
          else
            val items = rows.collect { case (Some(title), Some(deadline)) =>
              ProjectCheckpoint(SafeString.trust(title), deadline)
            }
            Some(ProjectCheckpoints(id, items))
        } yield result

        runDoobie(query)

      override def getCurrent: EitherT[F, RepositoryError, Option[ProjectCheckpoints]] =
        val query = sql"""
          SELECT c.checkpoints_id, ci.title, ci.deadline
          FROM checkpoints c
          JOIN checkpoint_items ci ON c.checkpoints_id = ci.checkpoints_id
          WHERE c.checkpoints_id = COALESCE(
            (
              SELECT checkpoints_id
              FROM checkpoint_items
              GROUP BY checkpoints_id
              HAVING CURRENT_DATE BETWEEN MIN(deadline) AND MAX(deadline)
              ORDER BY MIN(deadline)
              LIMIT 1
            ),
            (
              SELECT checkpoints_id
              FROM checkpoint_items
              WHERE deadline >= CURRENT_DATE
              GROUP BY checkpoints_id
              ORDER BY MIN(deadline)
              LIMIT 1
            )
          )
          ORDER BY ci.deadline
        """.query[(String, String, LocalDate)].to[List].map { rows =>
          rows.headOption.map { row =>
            ProjectCheckpoints(
              ProjectCheckpointId.unsafe(row._1),
              rows.map(item => ProjectCheckpoint(SafeString.trust(item._2), item._3))
            )
          }
        }

        runDoobie(query)

      override def findAll(offset: Int, limit: Int): EitherT[F, RepositoryError, FindAllCheckpointsResult] =
        val query: ConnectionIO[FindAllCheckpointsResult] = for {
          total <- sql"SELECT COUNT(*) FROM checkpoints".query[Long].unique

          rows <- sql"""
                     SELECT c.checkpoints_id, ci.title, ci.deadline
                     FROM (
                       SELECT checkpoints_id FROM checkpoints
                      ORDER BY checkpoints_id
                      LIMIT $limit OFFSET $offset
                    ) c
                    LEFT JOIN checkpoint_items ci ON c.checkpoints_id = ci.checkpoints_id
                    ORDER BY c.checkpoints_id, ci.deadline ASC
                   """.query[(String, Option[String], Option[LocalDate])].to[List]

          checkpoints = rows
            .groupBy(_._1)
            .toList
            .sortBy(_._1)
            .map { case (checkpointsId, items) =>
              val id = ProjectCheckpointId.unsafe(checkpointsId)
              val checkpointsList = items.collect { case (_, Some(title), Some(deadline)) =>
                ProjectCheckpoint(SafeString.trust(title), deadline)
              }
              ProjectCheckpoints(id, checkpointsList)
            }
        } yield FindAllCheckpointsResult(checkpoints, total, offset, limit)

        runDoobie(query)

      override def update(id: ProjectCheckpointId, checkpoints: List[ProjectCheckpoint]): EitherT[F, RepositoryError, Int] =
        val transaction: ConnectionIO[Either[RepositoryError, Int]] = for {
          _ <- sql"SELECT pg_advisory_xact_lock(hashtext('checkpoint_periods'))".query[Unit].unique
          overlaps <- overlapsExisting(checkpoints, Some(id))
          result <-
            if overlaps then overlapError.asLeft[Int].pure[ConnectionIO]
            else
              for {
                updated <- sql"SELECT COUNT(*) FROM checkpoints WHERE checkpoints_id = ${id.value}".query[Int].unique
                _ <- sql"DELETE FROM checkpoint_items WHERE checkpoints_id = ${id.value}".update.run
                _ <- checkpoints.traverse { checkpoint =>
                  sql"""
                          INSERT INTO checkpoint_items (checkpoints_id, title, deadline)
                          VALUES (${id.value}, ${checkpoint.title.value}, ${checkpoint.deadline})
                        """.update.run
                }
              } yield updated.asRight[RepositoryError]
        } yield result

        runDoobie(transaction).subflatMap(identity)

      override def delete(id: ProjectCheckpointId): EitherT[F, RepositoryError, Int] =
        runDoobie(sql"DELETE FROM checkpoints WHERE checkpoints_id = ${id.value}".update.run)
