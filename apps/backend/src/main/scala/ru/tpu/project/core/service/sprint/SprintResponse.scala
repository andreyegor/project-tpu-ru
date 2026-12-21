package ru.tpu.project.core.service.sprint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import java.time.LocalDate

import ru.tpu.project.core.domain.common.time.given
import ru.tpu.project.core.domain.project.sprint.Sprint
import ru.tpu.project.core.domain.project.sprint.SprintId

case class SprintResponse(
  id: SprintId,
  startDate: LocalDate,
  endDate: LocalDate,
  isCurrent: Boolean
)

object SprintResponse:
  given Encoder[SprintResponse] = deriveEncoder[SprintResponse]
  given Decoder[SprintResponse] = deriveDecoder[SprintResponse]
  given Schema[SprintResponse] = Schema.derived[SprintResponse]

  def fromSprint(s: Sprint, isCurrent: Boolean): SprintResponse =
    SprintResponse(
      id = s.sprintId,
      startDate = s.startDate,
      endDate = s.endDate,
      isCurrent = isCurrent
    )
