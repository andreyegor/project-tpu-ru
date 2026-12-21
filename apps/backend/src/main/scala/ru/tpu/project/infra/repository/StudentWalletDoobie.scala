package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import ru.tpu.project.core.algebra.repository.score.StudentWalletRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.score.ScoreAmount
import ru.tpu.project.core.domain.score.ScoreTransaction
import ru.tpu.project.core.domain.score.StudentWallet
import ru.tpu.project.core.domain.score.TransactionType
import ru.tpu.project.core.domain.user.UserId

object StudentWalletDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): StudentWalletRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new StudentWalletRepository[F]:

      private given Read[StudentWallet] = Read[(ScoreAmount, ScoreAmount, ScoreAmount)].map:
        case (target, current, store) =>
          StudentWallet.create(target, current, store).fold(err => throw err, identity)

      override def findWallet(studentId: UserId): EitherT[F, RepositoryError, StudentWallet] =
        val query = sql"""
          SELECT discipline_target, current_discipline_score, store_currency
          FROM student_score_balances
          WHERE student_id = $studentId
        """.query[StudentWallet].option

        runDoobie(query).flatMap:
          case Some(wallet) => EitherT.rightT[F, RepositoryError](wallet)
          case None =>
            val defaultTarget = ScoreAmount.fromInt(60).fold(err => throw err, identity)
            val defaultWallet = StudentWallet.create(defaultTarget, ScoreAmount.Zero, ScoreAmount.Zero).fold(err => throw err, identity)
            val insert = sql"""
              INSERT INTO student_score_balances (student_id, discipline_target, current_discipline_score, store_currency)
              VALUES ($studentId, ${defaultWallet.disciplineTarget}, ${defaultWallet.currentDisciplineScore}, ${defaultWallet.storeCurrency})
              ON CONFLICT (student_id) DO NOTHING
            """.update.run

            runDoobie(insert.as(defaultWallet))

      override def saveWallet(studentId: UserId, wallet: StudentWallet): EitherT[F, RepositoryError, Unit] =
        val update = sql"""
          INSERT INTO student_score_balances (student_id, discipline_target, current_discipline_score, store_currency)
          VALUES ($studentId, ${wallet.disciplineTarget}, ${wallet.currentDisciplineScore}, ${wallet.storeCurrency})
          ON CONFLICT (student_id) DO UPDATE SET
            discipline_target = EXCLUDED.discipline_target,
            current_discipline_score = EXCLUDED.current_discipline_score,
            store_currency = EXCLUDED.store_currency
        """.update.run

        runDoobie(update.void)

      override def addTransaction(transaction: ScoreTransaction): EitherT[F, RepositoryError, Unit] =
        val (txTypeStr, sprintId, projectId, weekNum, adminId, reason) = transaction.transactionType match
          case TransactionType.EarnedFromSprint(sId, pId, wNum) =>
            ("EarnedFromSprint", Some(sId), Some(pId), Some(wNum), None, None)
          case TransactionType.AdminAdjustment(rsn, aId) =>
            ("AdminAdjustment", None, None, None, Some(aId), Some(rsn))

        val insert = sql"""
          INSERT INTO score_transactions (
            id, student_id, amount, is_credit, tx_type,
            sprint_id, project_id, week_number, admin_id, reason, created_at
          ) VALUES (
            ${transaction.id}, ${transaction.studentId}, ${transaction.amount}, ${transaction.isCredit}, $txTypeStr,
            $sprintId, $projectId, $weekNum, $adminId, $reason, ${transaction.createdAt}
          )
        """.update.run

        runDoobie(insert.void)
