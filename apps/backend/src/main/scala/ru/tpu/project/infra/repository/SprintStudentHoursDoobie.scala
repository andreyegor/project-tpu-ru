package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant
import java.time.LocalDate

import ru.tpu.project.core.algebra.repository.sprint.HoursSubmitOutcome
import ru.tpu.project.core.algebra.repository.sprint.SprintStudentHoursRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.SprintId
import ru.tpu.project.core.domain.project.sprint.WeekNumber
import ru.tpu.project.core.domain.project.sprint.WorkHours
import ru.tpu.project.core.domain.project.sprint.dto.StudentHoursInput
import ru.tpu.project.core.domain.score.ScoreAmount
import ru.tpu.project.core.domain.score.ScoreTransaction
import ru.tpu.project.core.domain.score.StudentWallet
import ru.tpu.project.core.domain.score.TransactionId
import ru.tpu.project.core.domain.score.TransactionType
import ru.tpu.project.core.domain.user.UserId

object SprintStudentHoursDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): SprintStudentHoursRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new SprintStudentHoursRepository[F]:

      private given Read[StudentWallet] = Read[(ScoreAmount, ScoreAmount, ScoreAmount)].map:
        case (target, current, store) =>
          StudentWallet.create(target, current, store).fold(err => throw err, identity)

      override def findHoursForSprint(
        sprintId: SprintId,
        projectId: ProjectId
      ): EitherT[F, RepositoryError, List[(UserId, WeekNumber, WorkHours)]] =
        runDoobie(findHours(sprintId, projectId))

      override def findHoursForProject(
        projectId: ProjectId
      ): EitherT[F, RepositoryError, List[(UserId, SprintId, WeekNumber, WorkHours)]] =
        val query = sql"""
          SELECT student_id, sprint_id, week_number, hours_worked
          FROM sprint_student_hours
          WHERE project_id = $projectId
        """.query[(UserId, SprintId, WeekNumber, WorkHours)].to[List]

        runDoobie(query)

      override def findActiveStudentIds(
        projectId: ProjectId
      ): EitherT[F, RepositoryError, List[UserId]] =
        val query = sql"""
          SELECT DISTINCT p.user_id
          FROM project_role_places p
          JOIN project_roles r ON r.role_id = p.role_id
          WHERE r.project_id = $projectId
        """.query[UserId].to[List]

        runDoobie(query)

      override def hasUngradedPastSprints(
        projectId: ProjectId,
        projectStartDate: LocalDate,
        projectEndDate: LocalDate,
        activeStudentIds: List[UserId],
        currentDate: LocalDate
      ): EitherT[F, RepositoryError, Boolean] =
        if activeStudentIds.isEmpty then EitherT.rightT[F, RepositoryError](false)
        else
          val query = sql"""
            SELECT EXISTS (
              SELECT 1
              FROM (
                -- Текущие студенты проекта и дата их вступления
                SELECT p.user_id, MIN(p.joined_at) AS joined_at
                FROM project_role_places p
                JOIN project_roles r ON r.role_id = p.role_id
                WHERE r.project_id = $projectId
                GROUP BY p.user_id
              ) st
              -- Прошедшие спринты в окне проекта, которые завершились уже после вступления студента
              JOIN sprints s
                ON s.end_date < $currentDate
               AND s.end_date >= $projectStartDate
               AND s.start_date <= $projectEndDate
               AND s.end_date >= st.joined_at::date

              CROSS JOIN (VALUES (1), (2)) AS w(week_number)

              LEFT JOIN sprint_student_hours h
                ON h.sprint_id = s.sprint_id
               AND h.project_id = $projectId
               AND h.student_id = st.user_id
               AND h.week_number = w.week_number
              -- Если часов нет хотя бы за одну неделю — проект заблокирован
              WHERE h.hours_worked IS NULL
            )
          """.query[Boolean].unique

          runDoobie(query)

      /**
       * Студенты обрабатываются в порядке возрастания id, поэтому конкурирующие транзакции
       * берут блокировки в одинаковом порядке и не создают дедлок.
       */
      override def submitHoursBatch(
        sprintId: SprintId,
        projectId: ProjectId,
        records: List[StudentHoursInput],
        now: Instant
      ): EitherT[F, RepositoryError, HoursSubmitOutcome] =
        if records.isEmpty then EitherT.rightT[F, RepositoryError](HoursSubmitOutcome.Applied)
        else
          val dedupedRecords = records
            .groupBy(rec => (rec.studentId, rec.weekNumber))
            .values
            .map(_.last)
            .toList
            .sortBy(_.studentId)

          val students = dedupedRecords.map(_.studentId).distinct

          val program: ConnectionIO[Either[HoursSubmitOutcome, Unit]] =
            for
              _ <- students.traverse_(st => ensureWalletRow(st))
              lockedWallets <- students.traverse(st => lockWallet(st))
              walletMap = students.zip(lockedWallets).toMap

              existingHours <- findHours(sprintId, projectId)
              prevMap = existingHours.map { case (st, w, h) => ((st, w), h.value) }.toMap

              decrease = dedupedRecords.find(rec => isDecrease(rec, prevMap))

              result <- decrease match
                case Some(rec) =>
                  val prevValue = prevMap.getOrElse((rec.studentId, rec.weekNumber), 0)
                  HoursSubmitOutcome
                    .DecreaseRejected(
                      rec.studentId,
                      rec.weekNumber,
                      WorkHours.fromInt(prevValue).fold(err => throw err, identity),
                      rec.hours
                    )
                    .asLeft[Unit]
                    .pure[ConnectionIO]
                case None =>
                  applyRecords(dedupedRecords, prevMap, walletMap, sprintId, projectId, now)
                    .map(_ => ().asRight[HoursSubmitOutcome])
            yield result

          runDoobie(program).map(_.fold(identity, _ => HoursSubmitOutcome.Applied))

      private def isDecrease(
        rec: StudentHoursInput,
        prevMap: Map[(UserId, WeekNumber), Int]
      ): Boolean =
        prevMap.getOrElse((rec.studentId, rec.weekNumber), 0) > rec.hours.value

      private def applyRecords(
        records: List[StudentHoursInput],
        prevMap: Map[(UserId, WeekNumber), Int],
        walletMap: Map[UserId, StudentWallet],
        sprintId: SprintId,
        projectId: ProjectId,
        now: Instant
      ): ConnectionIO[Unit] =
        def deltaOf(rec: StudentHoursInput): Int =
          rec.hours.value - prevMap.getOrElse((rec.studentId, rec.weekNumber), 0)
        val earnedByStudent: List[(UserId, Int)] =
          records
            .groupBy(_.studentId)
            .toList
            .map { case (studentId, recs) => (studentId, recs.map(deltaOf).sum) }
            .filter { case (_, earned) => earned > 0 }

        for // help
          _ <- records.traverse_(rec => upsertHoursRow(sprintId, projectId, rec))
          _ <- earnedByStudent.traverse_ { case (studentId, earned) =>
            creditWallet(studentId, earned, walletMap(studentId))
          }
          _ <- records.traverse_ { rec =>
            val delta = deltaOf(rec)
            if delta > 0 then
              insertEarnedTransaction(rec, delta, sprintId, projectId, now)
            else ().pure[ConnectionIO]
          }
        yield ()

      private def upsertHoursRow(
        sprintId: SprintId,
        projectId: ProjectId,
        rec: StudentHoursInput
      ): ConnectionIO[Unit] =
        sql"""
          INSERT INTO sprint_student_hours (sprint_id, project_id, student_id, week_number, hours_worked)
          VALUES ($sprintId, $projectId, ${rec.studentId}, ${rec.weekNumber}, ${rec.hours})
          ON CONFLICT (sprint_id, project_id, student_id, week_number)
          DO UPDATE SET hours_worked = EXCLUDED.hours_worked
        """.update.run.void

      private def creditWallet(
        studentId: UserId,
        earned: Int,
        wallet: StudentWallet
      ): ConnectionIO[Unit] =
        val amount = ScoreAmount.fromInt(earned).fold(err => throw err, identity)
        saveWallet(studentId, wallet.addEarnedHours(amount))

      private def insertEarnedTransaction(
        rec: StudentHoursInput,
        delta: Int,
        sprintId: SprintId,
        projectId: ProjectId,
        now: Instant
      ): ConnectionIO[Unit] =
        insertTransaction(
          ScoreTransaction(
            id = TransactionId.random,
            studentId = rec.studentId,
            amount = ScoreAmount.fromInt(delta).fold(err => throw err, identity),
            isCredit = true,
            transactionType = TransactionType.EarnedFromSprint(sprintId, projectId, rec.weekNumber),
            createdAt = now
          )
        )

      private def ensureWalletRow(studentId: UserId): ConnectionIO[Unit] =
        sql"""
          INSERT INTO student_score_balances (student_id, discipline_target, current_discipline_score, store_currency)
          VALUES ($studentId, 60, 0, 0)
          ON CONFLICT (student_id) DO NOTHING
        """.update.run.void

      private def lockWallet(studentId: UserId): ConnectionIO[StudentWallet] =
        sql"""
          SELECT discipline_target, current_discipline_score, store_currency
          FROM student_score_balances
          WHERE student_id = $studentId
          FOR UPDATE
        """.query[StudentWallet].unique

      private def findHours(
        sprintId: SprintId,
        projectId: ProjectId
      ): ConnectionIO[List[(UserId, WeekNumber, WorkHours)]] =
        sql"""
          SELECT student_id, week_number, hours_worked
          FROM sprint_student_hours
          WHERE sprint_id = $sprintId AND project_id = $projectId
        """.query[(UserId, WeekNumber, WorkHours)].to[List]

      private def saveWallet(studentId: UserId, wallet: StudentWallet): ConnectionIO[Unit] =
        sql"""
          INSERT INTO student_score_balances (student_id, discipline_target, current_discipline_score, store_currency)
          VALUES ($studentId, ${wallet.disciplineTarget}, ${wallet.currentDisciplineScore}, ${wallet.storeCurrency})
          ON CONFLICT (student_id) DO UPDATE SET
            discipline_target = EXCLUDED.discipline_target,
            current_discipline_score = EXCLUDED.current_discipline_score,
            store_currency = EXCLUDED.store_currency
        """.update.run.void

      private def insertTransaction(transaction: ScoreTransaction): ConnectionIO[Unit] =
        val (txTypeStr, sprintId, projectId, weekNum, adminId, reason) = transaction.transactionType match
          case TransactionType.EarnedFromSprint(sId, pId, wNum) =>
            ("EarnedFromSprint", Some(sId), Some(pId), Some(wNum), None, None)
          case TransactionType.AdminAdjustment(rsn, aId) =>
            ("AdminAdjustment", None, None, None, Some(aId), Some(rsn))

        sql"""
          INSERT INTO score_transactions (
            id, student_id, amount, is_credit, tx_type,
            sprint_id, project_id, week_number, admin_id, reason, created_at
          ) VALUES (
            ${transaction.id}, ${transaction.studentId}, ${transaction.amount}, ${transaction.isCredit}, $txTypeStr,
            $sprintId, $projectId, $weekNum, $adminId, $reason, ${transaction.createdAt}
          )
        """.update.run.void
