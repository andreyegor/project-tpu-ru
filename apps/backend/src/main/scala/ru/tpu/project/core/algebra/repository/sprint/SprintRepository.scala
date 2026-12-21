package ru.tpu.project.core.algebra.repository.sprint

import cats.data.EitherT

import java.time.LocalDate

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.sprint.Sprint
import ru.tpu.project.core.domain.project.sprint.SprintId

trait SprintRepository[F[_]]:
  def saveMany(sprints: List[Sprint]): EitherT[F, RepositoryError, Unit]
  def find(id: SprintId): EitherT[F, RepositoryError, Option[Sprint]]
  def findCurrentSprints(today: LocalDate): EitherT[F, RepositoryError, List[Sprint]]
  def findByMonth(year: Int, month: Int): EitherT[F, RepositoryError, List[Sprint]]
  def findByDateRange(startDate: LocalDate, endDate: LocalDate): EitherT[F, RepositoryError, List[Sprint]]
