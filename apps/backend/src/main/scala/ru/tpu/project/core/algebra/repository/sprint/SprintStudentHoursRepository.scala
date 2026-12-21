package ru.tpu.project.core.algebra.repository.sprint

import cats.data.EitherT

import java.time.Instant
import java.time.LocalDate

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.SprintId
import ru.tpu.project.core.domain.project.sprint.WeekNumber
import ru.tpu.project.core.domain.project.sprint.WorkHours
import ru.tpu.project.core.domain.project.sprint.dto.StudentHoursInput
import ru.tpu.project.core.domain.user.UserId

enum HoursSubmitOutcome:
  case Applied
  case DecreaseRejected(
    studentId: UserId,
    weekNumber: WeekNumber,
    prevHours: WorkHours,
    requestedHours: WorkHours
  )

trait SprintStudentHoursRepository[F[_]]:
  def findHoursForSprint(
    sprintId: SprintId,
    projectId: ProjectId
  ): EitherT[F, RepositoryError, List[(UserId, WeekNumber, WorkHours)]]

  def findActiveStudentIds(
    projectId: ProjectId
  ): EitherT[F, RepositoryError, List[UserId]]

  def hasUngradedPastSprints(
    projectId: ProjectId,
    projectStartDate: LocalDate,
    projectEndDate: LocalDate,
    activeStudentIds: List[UserId],
    currentDate: LocalDate
  ): EitherT[F, RepositoryError, Boolean]

  /**
   * upsert часов + FOR UPDATE на строки часов и кошельков + начисление баллов
   * в кошелёк + запись транзакций EarnedFromSprint.
   */
  def submitHoursBatch(
    sprintId: SprintId,
    projectId: ProjectId,
    records: List[StudentHoursInput],
    now: Instant
  ): EitherT[F, RepositoryError, HoursSubmitOutcome]

  def findHoursForProject(
    projectId: ProjectId
  ): EitherT[F, RepositoryError, List[(UserId, SprintId, WeekNumber, WorkHours)]]
