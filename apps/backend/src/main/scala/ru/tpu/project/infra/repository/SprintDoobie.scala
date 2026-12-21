package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.LocalDate

import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.sprint.Sprint
import ru.tpu.project.core.domain.project.sprint.SprintId

object SprintDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): SprintRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new SprintRepository[F]:

      private given Read[Sprint] = Read[(SprintId, LocalDate, LocalDate)].map { case (id, start, end) =>
        Sprint.create(id, start, end).fold(err => throw err, identity)
      }

      override def saveMany(sprints: List[Sprint]): EitherT[F, RepositoryError, Unit] =
        if sprints.isEmpty then EitherT.rightT[F, RepositoryError](())
        else
          val sql = """
            INSERT INTO sprints (sprint_id, start_date, end_date)
            VALUES (?, ?, ?)
            ON CONFLICT (sprint_id) DO NOTHING
          """
          val update = Update[(SprintId, LocalDate, LocalDate)](sql).updateMany(sprints.map(s => (s.sprintId, s.startDate, s.endDate)))
          runDoobie(update.void)

      override def find(id: SprintId): EitherT[F, RepositoryError, Option[Sprint]] =
        val query = sql"""
          SELECT sprint_id, start_date, end_date
          FROM sprints
          WHERE sprint_id = $id
        """.query[Sprint].option

        runDoobie(query)

      override def findCurrentSprints(today: LocalDate): EitherT[F, RepositoryError, List[Sprint]] =
        val query = sql"""
          SELECT sprint_id, start_date, end_date
          FROM sprints
          WHERE start_date <= $today AND end_date >= $today
          ORDER BY start_date ASC
        """.query[Sprint].to[List]

        runDoobie(query)

      override def findByMonth(year: Int, month: Int): EitherT[F, RepositoryError, List[Sprint]] =
        val query = sql"""
          SELECT sprint_id, start_date, end_date
          FROM sprints
          WHERE EXTRACT(YEAR FROM start_date)::int = $year AND EXTRACT(MONTH FROM start_date)::int = $month
          ORDER BY start_date ASC
        """.query[Sprint].to[List]

        runDoobie(query)

      override def findByDateRange(startDate: LocalDate, endDate: LocalDate): EitherT[F, RepositoryError, List[Sprint]] =
        val query = sql"""
          SELECT sprint_id, start_date, end_date
          FROM sprints
          WHERE start_date <= $endDate AND end_date >= $startDate
          ORDER BY start_date ASC
        """.query[Sprint].to[List]

        runDoobie(query)
