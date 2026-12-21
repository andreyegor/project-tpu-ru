package ru.tpu.project.core.domain.project.sprint.dto

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.GradingState
import ru.tpu.project.core.domain.project.sprint.SprintId
import ru.tpu.project.core.domain.project.sprint.WeekNumber
import ru.tpu.project.core.domain.project.sprint.WorkHours
import ru.tpu.project.core.domain.user.UserId

case class WeekGradingStatus(
  weekNumber: WeekNumber,
  hours: Option[WorkHours],
  state: GradingState
)

object WeekGradingStatus:
  given Encoder[WeekGradingStatus] = deriveEncoder[WeekGradingStatus]
  given Decoder[WeekGradingStatus] = deriveDecoder[WeekGradingStatus]
  given Schema[WeekGradingStatus] = Schema.derived[WeekGradingStatus]

case class StudentGradingStatus(
  studentId: UserId,
  studentName: String,
  weeks: List[WeekGradingStatus]
)

object StudentGradingStatus:
  given Encoder[StudentGradingStatus] = deriveEncoder[StudentGradingStatus]
  given Decoder[StudentGradingStatus] = deriveDecoder[StudentGradingStatus]
  given Schema[StudentGradingStatus] = Schema.derived[StudentGradingStatus]

case class SprintGradingStatusResponse(
  sprintId: SprintId,
  overallState: GradingState,
  students: List[StudentGradingStatus]
)

object SprintGradingStatusResponse:
  given Encoder[SprintGradingStatusResponse] = deriveEncoder[SprintGradingStatusResponse]
  given Decoder[SprintGradingStatusResponse] = deriveDecoder[SprintGradingStatusResponse]
  given Schema[SprintGradingStatusResponse] = Schema.derived[SprintGradingStatusResponse]

case class StudentHoursInput(
  studentId: UserId,
  weekNumber: WeekNumber,
  hours: WorkHours
)

object StudentHoursInput:
  given Encoder[StudentHoursInput] = deriveEncoder[StudentHoursInput]
  given Decoder[StudentHoursInput] = deriveDecoder[StudentHoursInput]
  given Schema[StudentHoursInput] = Schema.derived[StudentHoursInput]

case class SubmitSprintHoursPayload(
  records: List[StudentHoursInput]
)

object SubmitSprintHoursPayload:
  given Encoder[SubmitSprintHoursPayload] = deriveEncoder[SubmitSprintHoursPayload]
  given Decoder[SubmitSprintHoursPayload] = deriveDecoder[SubmitSprintHoursPayload]
  given Schema[SubmitSprintHoursPayload] = Schema.derived[SubmitSprintHoursPayload]

case class StudentSprintHoursSummary(
  sprintId: SprintId,
  hoursByWeeks: List[Option[WorkHours]],
  totalHours: Int
)

object StudentSprintHoursSummary:
  given Encoder[StudentSprintHoursSummary] = deriveEncoder[StudentSprintHoursSummary]
  given Decoder[StudentSprintHoursSummary] = deriveDecoder[StudentSprintHoursSummary]
  given Schema[StudentSprintHoursSummary] = Schema.derived[StudentSprintHoursSummary]

case class StudentTimesheetSummary(
  studentId: UserId,
  studentName: String,
  totalHours: Int,
  sprints: List[StudentSprintHoursSummary]
)

object StudentTimesheetSummary:
  given Encoder[StudentTimesheetSummary] = deriveEncoder[StudentTimesheetSummary]
  given Decoder[StudentTimesheetSummary] = deriveDecoder[StudentTimesheetSummary]
  given Schema[StudentTimesheetSummary] = Schema.derived[StudentTimesheetSummary]

case class ProjectTimesheetSummaryResponse(
  projectId: ProjectId,
  students: List[StudentTimesheetSummary]
)

object ProjectTimesheetSummaryResponse:
  given Encoder[ProjectTimesheetSummaryResponse] = deriveEncoder[ProjectTimesheetSummaryResponse]
  given Decoder[ProjectTimesheetSummaryResponse] = deriveDecoder[ProjectTimesheetSummaryResponse]
  given Schema[ProjectTimesheetSummaryResponse] = Schema.derived[ProjectTimesheetSummaryResponse]
