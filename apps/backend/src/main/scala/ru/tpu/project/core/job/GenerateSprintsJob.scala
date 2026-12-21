package ru.tpu.project.core.job

import cats.effect.Async
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import java.time.YearMonth

import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.project.sprint.Sprint

object GenerateSprintsJob:

  // Метод для ручного запуска, мне кажется будет полезно оставить api для админа для ручного запуска этой джобы
  def runForMonthsRange[F[_]: Async](
    sprintRepo: SprintRepository[F],
    fromMonth: YearMonth,
    toMonth: YearMonth
  )(using logger: Logger[F]
  ): F[Unit] =
    val months = generateYearMonthList(fromMonth, toMonth)
    val task = for {
      sprints <- months.flatTraverse { ym =>
        cats.data.EitherT.fromEither[F](
          Sprint.calculateDefaultSprints(ym).map { case (s1, s2) => List(s1, s2) }
        ).leftWiden[AppError]
      }
      _ <- sprintRepo.saveMany(sprints).leftWiden[AppError]
    } yield (months.size, sprints.size)

    task.value.flatMap:
      case Right((mCount, sCount)) =>
        logger.info(s"GenerateSprintsJob: processed $mCount months ($sCount sprints) from $fromMonth to $toMonth")
      case Left(err) =>
        logger.error(s"GenerateSprintsJob failed: ${err.code} ${err.msg}")

  def run[F[_]: Async](
    sprintRepo: SprintRepository[F],
    monthsAhead: Int = 3
  )(using logger: Logger[F]
  ): F[Unit] =
    val current = YearMonth.now()
    val target = current.plusMonths(monthsAhead.toLong)
    runForMonthsRange(sprintRepo, current, target)

  private def generateYearMonthList(from: YearMonth, to: YearMonth): List[YearMonth] =
    if from.isAfter(to) then Nil
    else
      val buf = scala.collection.mutable.ListBuffer[YearMonth]()
      var curr = from
      while !curr.isAfter(to) do
        buf += curr
        curr = curr.plusMonths(1)
      buf.toList
