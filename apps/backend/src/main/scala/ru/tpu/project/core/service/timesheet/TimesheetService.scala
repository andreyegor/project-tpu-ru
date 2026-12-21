package ru.tpu.project.core.service.timesheet

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import scala.math.Ordered.orderingToOrdered

import java.time.Clock
import java.time.LocalDate

import ru.tpu.project.core.algebra.repository.project.ProjectOverrideRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.sprint.HoursSubmitOutcome
import ru.tpu.project.core.algebra.repository.sprint.SprintRepository
import ru.tpu.project.core.algebra.repository.sprint.SprintStudentHoursRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.project.sprint.dto.*
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability

trait TimesheetService[F[_]]:
  def getGradingStatus(
    projectId: ProjectId,
    sprintId: SprintId,
    currentUserId: UserId
  ): EitherT[F, AppError, SprintGradingStatusResponse]

  def getProjectTimesheetSummary(
    projectId: ProjectId,
    currentUserId: UserId
  ): EitherT[F, AppError, ProjectTimesheetSummaryResponse]

  def submitSprintHours(
    projectId: ProjectId,
    sprintId: SprintId,
    payload: SubmitSprintHoursPayload,
    currentUserId: UserId
  ): EitherT[F, AppError, Unit]

  def unblockProject(
    projectId: ProjectId,
    adminUserId: UserId
  ): EitherT[F, AppError, Unit]

object TimesheetService:

  def impl[F[_]: Async](
    projectRepo: ProjectRepository[F],
    sprintRepo: SprintRepository[F],
    hoursRepo: SprintStudentHoursRepository[F],
    overrideRepo: ProjectOverrideRepository[F],
    userRepo: UserRepository[F],
    clock: Clock = Clock.systemUTC()
  ): TimesheetService[F] = new TimesheetService[F]:

    override def getGradingStatus(
      projectId: ProjectId,
      sprintId: SprintId,
      currentUserId: UserId
    ): EitherT[F, AppError, SprintGradingStatusResponse] =
      for {
        currentUser <- userRepo.find(currentUserId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $currentUserId not found"): AppError)
        }

        project <- projectRepo.find(projectId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("PROJECT_NOT_FOUND", s"Project $projectId not found"): AppError)
        }

        sprint <- sprintRepo.find(sprintId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("SPRINT_NOT_FOUND", s"Sprint $sprintId not found"): AppError)
        }

        _ <- validateSprintBelongsToProject(sprint, project)

        activeStudentIds <- hoursRepo.findActiveStudentIds(projectId).leftWiden[AppError]
        activeUsers <- userRepo.findMany(activeStudentIds).leftWiden[AppError]
        hoursList <- hoursRepo.findHoursForSprint(sprintId, projectId).leftWiden[AppError]

        nowInstant = clock.instant()
        nowDate = LocalDate.ofInstant(nowInstant, clock.getZone)

        (projectStart, projectEnd) <- EitherT.fromEither[F](projectSprintRange(project))

        hasUngradedPast <- hoursRepo
          .hasUngradedPastSprints(projectId, projectStart, projectEnd, activeStudentIds, nowDate)
          .leftWiden[AppError]
        isOverrideActive <- overrideRepo.isOverrideActive(projectId, nowInstant).leftWiden[AppError]

        isBlocked = hasUngradedPast && !isOverrideActive

        hoursMap = hoursList.map { case (uId, wNum, h) => ((uId, wNum.value), h) }.toMap

        w1Thursday = sprint.startDate.plusDays(3)
        w1End = sprint.startDate.plusDays(6)
        w2Thursday = sprint.startDate.plusDays(10)
        sprintEnd = sprint.endDate

        studentStatuses = activeUsers.map { user =>
          val w1Hours = hoursMap.get((user.userId, 1))
          val w2Hours = hoursMap.get((user.userId, 2))

          val w1State = calculateStudentWeekState(1, w1Hours.isDefined, nowDate, w1Thursday, w1End, w2Thursday, sprintEnd, isOverrideActive)
          val w2State = calculateStudentWeekState(2, w2Hours.isDefined, nowDate, w1Thursday, w1End, w2Thursday, sprintEnd, isOverrideActive)

          StudentGradingStatus(
            studentId = user.userId,
            studentName = s"${user.meta.lastName} ${user.meta.firstName}",
            weeks = List(
              WeekGradingStatus(WeekNumber.First, w1Hours, w1State),
              WeekGradingStatus(WeekNumber.Second, w2Hours, w2State)
            )
          )
        }

        overallState =
          if isBlocked then GradingState.BlockedOverdue
          else deriveOverallState(studentStatuses.flatMap(_.weeks.map(_.state)))

        canGrade = hasGradingAccess(currentUser, project)
        isStudentInProject = studentStatuses.exists(_.studentId == currentUser.userId)
        _ <- EitherT.cond[F](
          canGrade || isStudentInProject,
          (),
          AccessError.Forbidden(
            "NOT_A_PROJECT_PARTICIPANT",
            s"User ${currentUser.userId.value} is not a participant of project ${projectId.value}"
          ): AppError
        )
        filteredStudents =
          if canGrade then studentStatuses
          else studentStatuses.filter(_.studentId == currentUser.userId)

      } yield SprintGradingStatusResponse(sprintId, overallState, filteredStudents)

    override def getProjectTimesheetSummary(
      projectId: ProjectId,
      currentUserId: UserId
    ): EitherT[F, AppError, ProjectTimesheetSummaryResponse] =
      for {
        currentUser <- userRepo.find(currentUserId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $currentUserId not found"): AppError)
        }

        project <- projectRepo.find(projectId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("PROJECT_NOT_FOUND", s"Project $projectId not found"): AppError)
        }

        (projectStart, projectEnd) <- EitherT.fromEither[F](projectSprintRange(project))
        projectSprints <- sprintRepo.findByDateRange(projectStart, projectEnd).leftWiden[AppError]
        sortedSprints = projectSprints.sortBy(_.startDate)

        activeStudentIds <- hoursRepo.findActiveStudentIds(projectId).leftWiden[AppError]
        allHours <- hoursRepo.findHoursForProject(projectId).leftWiden[AppError]

        allStudentIds = (activeStudentIds ++ allHours.map(_._1)).distinct
        usersList <- userRepo.findMany(allStudentIds).leftWiden[AppError]
        usersMap = usersList.map(u => u.userId -> u).toMap

        canGrade = hasGradingAccess(currentUser, project)
        isStudentInProject = allStudentIds.contains(currentUser.userId)
        _ <- EitherT.cond[F](
          canGrade || isStudentInProject,
          (),
          AccessError.Forbidden(
            "NOT_A_PROJECT_PARTICIPANT",
            s"User ${currentUser.userId.value} is not a participant of project ${projectId.value}"
          ): AppError
        )

        hoursMap = allHours.map { case (uId, sId, wNum, h) => ((uId, sId, wNum.value), h) }.toMap

        studentSummaries = allStudentIds.flatMap { uId =>
          usersMap.get(uId).map { user =>
            val sprints = sortedSprints.map { sprint =>
              val w1 = hoursMap.get((user.userId, sprint.sprintId, 1))
              val w2 = hoursMap.get((user.userId, sprint.sprintId, 2))
              val hoursByWeeks = List(w1, w2)
              val sprintTotal = hoursByWeeks.flatten.map(_.value).sum

              StudentSprintHoursSummary(
                sprintId = sprint.sprintId,
                hoursByWeeks = hoursByWeeks,
                totalHours = sprintTotal
              )
            }
            val overallTotal = sprints.map(_.totalHours).sum

            StudentTimesheetSummary(
              studentId = user.userId,
              studentName = s"${user.meta.lastName} ${user.meta.firstName}",
              totalHours = overallTotal,
              sprints = sprints
            )
          }
        }

        filteredStudents =
          if canGrade then studentSummaries
          else studentSummaries.filter(_.studentId == currentUser.userId)

      } yield ProjectTimesheetSummaryResponse(projectId, filteredStudents)

    override def submitSprintHours(
      projectId: ProjectId,
      sprintId: SprintId,
      payload: SubmitSprintHoursPayload,
      currentUserId: UserId
    ): EitherT[F, AppError, Unit] =
      for {
        currentUser <- userRepo.find(currentUserId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $currentUserId not found"): AppError)
        }

        project <- projectRepo.find(projectId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("PROJECT_NOT_FOUND", s"Project $projectId not found"): AppError)
        }

        sprint <- sprintRepo.find(sprintId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("SPRINT_NOT_FOUND", s"Sprint $sprintId not found"): AppError)
        }

        _ <- validateSprintBelongsToProject(sprint, project)

        // Капабилити mentor/admin
        _ <- EitherT.cond[F](
          hasGradingAccess(currentUser, project),
          (),
          AccessError.Forbidden("FORBIDDEN", "Only project owner with grading capability or admin can grade sprint hours"): AppError
        )

        nowInstant = clock.instant()
        nowDate = LocalDate.ofInstant(nowInstant, clock.getZone)

        isOverrideActive <- overrideRepo.isOverrideActive(projectId, nowInstant).leftWiden[AppError]

        // Check if sprint is closed and no active override
        _ <- EitherT.cond[F](
          nowDate <= sprint.endDate || isOverrideActive,
          (),
          AccessError.Forbidden("SPRINT_CLOSED", "Спринт завершен. Проставление часов заблокировано. Запросите разблокировку у администратора"): AppError
        )

        activeStudentIds <- hoursRepo.findActiveStudentIds(projectId).leftWiden[AppError]

        // Fail-Fast project blocking check
        (projectStart, projectEnd) <- EitherT.fromEither[F](projectSprintRange(project))
        hasUngradedPast <- hoursRepo
          .hasUngradedPastSprints(projectId, projectStart, projectEnd, activeStudentIds, nowDate)
          .leftWiden[AppError]
        _ <- EitherT.cond[F](
          !hasUngradedPast || isOverrideActive,
          (),
          AccessError.Forbidden("PROJECT_BLOCKED", "Проект заблокирован из-за задолженностей по прошедшим спринтам"): AppError
        )

        // Проверка на то, что студенты в payload участники проекта
        invalidStudents = payload.records.map(_.studentId).distinct.filterNot(activeStudentIds.toSet)
        _ <- EitherT.cond[F](
          invalidStudents.isEmpty,
          (),
          ValidationError.Invalid(
            "STUDENTS_NOT_IN_PROJECT",
            s"Students not in project $projectId: ${invalidStudents.map(_.value).mkString(", ")}"
          ): AppError
        )

        _ <- validateWeekWindows(sprint, payload.records.map(_.weekNumber).distinct, nowDate)

        // Часы + кошелёк + транзакции в единой Doobie-транзакции,
        outcome <- hoursRepo.submitHoursBatch(sprintId, projectId, payload.records, nowInstant).leftWiden[AppError]
        _ <- outcome match
          case HoursSubmitOutcome.Applied => EitherT.rightT[F, AppError](())
          case HoursSubmitOutcome.DecreaseRejected(studentId, weekNumber, prevHours, requestedHours) =>
            EitherT.leftT[F, Unit](
              ValidationError.Invalid(
                "HOURS_DECREASE_NOT_SUPPORTED", // TODO: уточнить про изменение часов в меньшую сторону, позже обновить отдельным pr если надо
                s"Уменьшение проставленных часов не поддерживается " +
                  s"(student ${studentId.value}, week ${weekNumber.value}: было $prevHours, запрос $requestedHours часов). " +
                  "Скорректируйте через администратора"
              ): AppError
            )

      } yield ()

    override def unblockProject(
      projectId: ProjectId,
      adminUserId: UserId
    ): EitherT[F, AppError, Unit] =
      for {
        adminUser <- userRepo.find(adminUserId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $adminUserId not found"): AppError)
        }

        _ <- EitherT.cond[F](
          adminUser.capabilities.contains(UserCapability.CanUnblockProjects),
          (),
          AccessError.Forbidden("FORBIDDEN", "Only admin can unblock projects"): AppError
        )

        nowInstant = clock.instant()
        allowedUntil = nowInstant.plus(java.time.Duration.ofDays(14))

        overrideObj = ProjectOverride(
          projectId = projectId,
          allowedUntil = allowedUntil,
          adminId = adminUser.userId,
          createdAt = nowInstant
        )

        _ <- overrideRepo.saveOverride(overrideObj).leftWiden[AppError]
      } yield ()

    private def hasGradingAccess(user: User, project: Project): Boolean =
      user.capabilities.contains(UserCapability.CanGradeAnySprintHours) ||
        (user.userId == project.ownerId && user.capabilities.contains(UserCapability.CanGradeOwnSprintHours))

    private def projectSprintRange(project: Project): Either[AppError, (LocalDate, LocalDate)] =
      val sortedCheckpoints = project.checkpoints.checkpoints.sortBy(_.deadline)
      sortedCheckpoints match
        // Вообще гарантировано минимум три чекпоинта, но на всякий случай обработал другие случаи.
        case Nil =>
          Left(ValidationError.Invalid("NO_CHECKPOINTS", s"Project ${project.id} has no checkpoints"): AppError)
        case single :: Nil =>
          Right((single.deadline, single.deadline))
        case _ =>
          Right((sortedCheckpoints(1).deadline, sortedCheckpoints.last.deadline))

    /**
     * Спринт относится к проекту, если его даты пересекаются с календарным окном проекта.
     * Спринты создаются с привязкой к половинам месяца и могут
     * вылезать за границы окна проекта
     */
    private def validateSprintBelongsToProject(sprint: Sprint, project: Project): EitherT[F, AppError, Unit] =
      for {
        (start, end) <- EitherT.fromEither[F](projectSprintRange(project))
        _ <- EitherT.cond[F](
          !sprint.endDate.isBefore(start) && !sprint.startDate.isAfter(end),
          (),
          AccessError.Forbidden(
            "SPRINT_OUT_OF_PROJECT_RANGE",
            s"Sprint ${sprint.sprintId.value} is outside of project ${project.id.value} period"
          ): AppError
        )
      } yield ()

    /**
     * Проставление часов за неделю до четверга запрещён - LOCKED_BEFORE_MIDWEEK
     * Пояснение откуда числа 3 и 10:
     * неделя 1 = дни 0..6, её четверг = start + 3; неделя 2 = дни 7..13,
     * её четверг = start + 10.
     */
    private def validateWeekWindows(
      sprint: Sprint,
      requestedWeeks: List[WeekNumber],
      nowDate: LocalDate
    ): EitherT[F, AppError, Unit] =
      val w1Thursday = sprint.startDate.plusDays(3)
      val w2Thursday = sprint.startDate.plusDays(10)

      val firstLocked = requestedWeeks.contains(WeekNumber.First) && nowDate < w1Thursday
      val secondLocked = requestedWeeks.contains(WeekNumber.Second) && nowDate < w2Thursday

      EitherT.cond[F](
        !firstLocked && !secondLocked,
        (),
        AccessError.Forbidden(
          "WEEK_NOT_OPEN_FOR_GRADING",
          s"Проставление часов за неделю открывается в четверг 00:00 (неделя 1: $w1Thursday, неделя 2: $w2Thursday)"
        ): AppError
      )

    private def calculateStudentWeekState(
      weekNumber: Int,
      hasHours: Boolean,
      nowDate: LocalDate,
      w1Thursday: LocalDate,
      w1End: LocalDate,
      w2Thursday: LocalDate,
      sprintEnd: LocalDate,
      isOverrideActive: Boolean
    ): GradingState =
      if hasHours then GradingState.Closed
      else if weekNumber == 1 then
        if nowDate < w1Thursday then GradingState.LockedBeforeMidweek
        else if nowDate <= w1End then GradingState.Open
        else if nowDate < w2Thursday then GradingState.WarningNeedsGrading
        else if nowDate <= sprintEnd then GradingState.DangerNeedsGrading
        else if isOverrideActive then GradingState.DangerNeedsGrading
        else GradingState.BlockedOverdue
      else
        if nowDate < w2Thursday then GradingState.LockedBeforeMidweek
        else if nowDate <= sprintEnd then GradingState.Open
        else if isOverrideActive then GradingState.DangerNeedsGrading
        else GradingState.BlockedOverdue

    // Приоритет состояний для агрегации: общий статус спринта - "худший" из статусов ячеек
    private val gradingStateSeverity: Map[GradingState, Int] =
      Map(
        GradingState.Closed -> 0,
        GradingState.LockedBeforeMidweek -> 1,
        GradingState.Open -> 2,
        GradingState.WarningNeedsGrading -> 3,
        GradingState.DangerNeedsGrading -> 4,
        GradingState.BlockedOverdue -> 5
      )

    // Пустой список (нет активных студентов) трактуется как Closed - оценивать нечего
    private def deriveOverallState(states: List[GradingState]): GradingState =
      states.maxByOption(gradingStateSeverity).getOrElse(GradingState.Closed)
