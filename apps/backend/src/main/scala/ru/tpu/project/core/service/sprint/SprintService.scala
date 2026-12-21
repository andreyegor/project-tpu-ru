package ru.tpu.project.core.service.sprint

import cats.data.EitherT
import cats.effect.Sync
import cats.syntax.all.*

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.Sprint

trait SprintService[F[_]]:
  def getCurrentSprints: EitherT[F, AppError, List[SprintResponse]]
  def getSprintsByMonth(yearOpt: Option[Int], monthOpt: Option[Int]): EitherT[F, AppError, List[SprintResponse]]
  def getSprintsByProject(projectId: ProjectId): EitherT[F, AppError, List[SprintResponse]]

object SprintService:
  def impl[F[_]: Sync](
    projectRepo: ProjectRepository[F],
    sprintRepo: SprintRepository[F]
  ): SprintService[F] =
    new SprintService[F]:

      override def getCurrentSprints: EitherT[F, AppError, List[SprintResponse]] =
        for {
          today <- EitherT.rightT[F, AppError](LocalDate.now())
          sprints <- sprintRepo.findCurrentSprints(today).leftWiden[AppError]
        } yield sprints.map(s => SprintResponse.fromSprint(s, isCurrent = true))

      override def getSprintsByMonth(
        yearOpt: Option[Int],
        monthOpt: Option[Int]
      ): EitherT[F, AppError, List[SprintResponse]] =
        for {
          today <- EitherT.rightT[F, AppError](LocalDate.now())

          year <- EitherT.fromEither[F](yearOpt match {
            case Some(y) if y <= 0 => Left(ValidationError.Invalid("INVALID_YEAR", "Year must be a positive integer"))
            case Some(y) => Right(y)
            case None => Right(today.getYear)
          })

          month <- EitherT.fromEither[F](monthOpt match {
            case Some(m) if m < 1 || m > 12 => Left(ValidationError.Invalid("INVALID_MONTH", "Month must be between 1 and 12"))
            case Some(m) => Right(m)
            case None => Right(today.getMonthValue)
          })

          sprints <- sprintRepo.findByMonth(year, month).leftWiden[AppError]

        } yield
          sprints.map { s =>
            val isCurrent = !today.isBefore(s.startDate) && !today.isAfter(s.endDate)
            SprintResponse.fromSprint(s, isCurrent)
          }

      override def getSprintsByProject(projectId: ProjectId): EitherT[F, AppError, List[SprintResponse]] =
        for {
          today <- EitherT.rightT[F, AppError](LocalDate.now())
          projectOpt <- projectRepo.find(projectId).leftWiden[AppError]
          project <- EitherT.fromOption[F](projectOpt, RepositoryError.NotFound("PROJECT_NOT_FOUND", s"Project $projectId not found"): AppError)

          createdLocalDate = project.createdAt.atZone(ZoneId.of("UTC")).toLocalDate
          sortedCheckpoints = project.checkpoints.checkpoints.sortBy(_.deadline)

          // Второй чекпоинт дата начала (index 1), последний чекпоинт - дата конца
          startDate = if sortedCheckpoints.length >= 2 then sortedCheckpoints(1).deadline else createdLocalDate
          endDate = if sortedCheckpoints.nonEmpty then sortedCheckpoints.last.deadline else startDate.plusMonths(4)

          _ <- ensureSprintsForDateRange(sprintRepo, startDate, endDate)
          sprints <- sprintRepo.findByDateRange(startDate, endDate).leftWiden[AppError]
        } yield
          sprints.map { s =>
            val isCurrent = !today.isBefore(s.startDate) && !today.isAfter(s.endDate)
            SprintResponse.fromSprint(s, isCurrent)
          }

      private def ensureSprintsForDateRange(
        sprintRepo: SprintRepository[F],
        startDate: LocalDate,
        endDate: LocalDate
      ): EitherT[F, AppError, Unit] =
        val startYM = YearMonth.from(startDate)
        val endYM = YearMonth.from(endDate)
        val months = generateYearMonthList(startYM, endYM)

        val sprintsResult = months.flatTraverse { ym =>
          EitherT.fromEither[F](
            Sprint.calculateDefaultSprints(ym).map { case (s1, s2) => List(s1, s2) }
          ).leftWiden[AppError]
        }

        for {
          sprints <- sprintsResult
          _ <- sprintRepo.saveMany(sprints).leftWiden[AppError]
        } yield ()

      private def generateYearMonthList(from: YearMonth, to: YearMonth): List[YearMonth] =
        if from.isAfter(to) then Nil
        else
          val buf = scala.collection.mutable.ListBuffer[YearMonth]()
          var curr = from
          while !curr.isAfter(to) do
            buf += curr
            curr = curr.plusMonths(1)
          buf.toList
