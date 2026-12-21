package ru.tpu.project.core.domain.project.sprint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import java.time.LocalDate
import java.time.YearMonth

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError

case class Sprint private (
  sprintId: SprintId,
  startDate: LocalDate,
  endDate: LocalDate
)

object Sprint:
  def create(
    sprintId: SprintId,
    startDate: LocalDate,
    endDate: LocalDate
  ): Either[AppError, Sprint] =
    if !startDate.isAfter(endDate) then
      Right(new Sprint(sprintId, startDate, endDate))
    else
      Left(ValidationError.Invalid("INVALID_SPRINT_DATES", "Дата начала спринта не может быть позже даты окончания"))

  def calculateDefaultSprints(
    yearMonth: YearMonth
  ): Either[AppError, (Sprint, Sprint)] =
    val firstDay = yearMonth.atDay(1)
    val lastDay = yearMonth.atEndOfMonth()
    val daysInMonth = yearMonth.lengthOfMonth()
    val halfDays = daysInMonth / 2

    val s1End = firstDay.plusDays(halfDays - 1)
    val s2Start = firstDay.plusDays(halfDays)

    val yearMonthStr = f"${yearMonth.getYear}%04d${yearMonth.getMonthValue}%02d"
    val id1 = SprintId.unsafe(s"${yearMonthStr}_S1")
    val id2 = SprintId.unsafe(s"${yearMonthStr}_S2")

    for {
      s1 <- create(id1, firstDay, s1End)
      s2 <- create(id2, s2Start, lastDay)
    } yield (s1, s2)

  given Encoder[Sprint] = deriveEncoder[Sprint]
  given Decoder[Sprint] = deriveDecoder[Sprint]
  given Schema[Sprint] = Schema.derived[Sprint]
