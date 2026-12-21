package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.complaint.ComplaintRepository
import ru.tpu.project.core.domain.complaint.*
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId

object ComplaintDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): ComplaintRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new ComplaintRepository[F]:

      private type ComplaintRow = (String, Int, Int, String, String, Instant, Option[Instant], Option[Int])

      private given complaintRead: Read[Complaint] =
        Read[ComplaintRow].map { case (cId, rId, tId, reason, statusStr, createdAt, resAt, resBy) =>
          Complaint(
            id = ComplaintId.unsafe(cId),
            reporterId = UserId(rId),
            targetUserId = UserId(tId),
            reason = reason,
            status = ComplaintStatus.fromString(statusStr).getOrElse(ComplaintStatus.Pending),
            createdAt = createdAt,
            resolvedAt = resAt,
            resolvedBy = resBy.map(UserId(_))
          )
        }

      override def create(reporterId: UserId, targetUserId: UserId, reason: String, now: Instant): EitherT[F, RepositoryError, ComplaintId] =
        val id = ComplaintId.random
        val query = sql"""
          INSERT INTO user_complaints (complaint_id, reporter_id, target_user_id, reason, status, created_at)
          VALUES (${id.value}, ${reporterId.value}, ${targetUserId.value}, $reason, ${ComplaintStatus.Pending.str}, $now)
        """.update.run.as(id)
        runDoobie(query)

      override def find(id: ComplaintId): EitherT[F, RepositoryError, Option[Complaint]] =
        val query = sql"""
          SELECT complaint_id, reporter_id, target_user_id, reason, status, created_at, resolved_at, resolved_by
          FROM user_complaints
          WHERE complaint_id = ${id.value}
        """.query[Complaint].option
        runDoobie(query)

      override def findPending(offset: Int, limit: Int): EitherT[F, RepositoryError, (List[Complaint], Long)] =
        val transaction: ConnectionIO[(List[Complaint], Long)] = for {
          total <- sql"SELECT COUNT(*) FROM user_complaints WHERE status = ${ComplaintStatus.Pending.str}"
            .query[Long].unique
          complaints <- sql"""
            SELECT complaint_id, reporter_id, target_user_id, reason, status, created_at, resolved_at, resolved_by
            FROM user_complaints
            WHERE status = ${ComplaintStatus.Pending.str}
            ORDER BY created_at ASC
            LIMIT $limit OFFSET $offset
          """.query[Complaint].to[List]
        } yield (complaints, total)

        runDoobie(transaction)

      override def updateStatus(id: ComplaintId, status: ComplaintStatus, resolvedBy: UserId, resolvedAt: Instant): EitherT[F, RepositoryError, Unit] =
        val query = sql"""
          UPDATE user_complaints
          SET status = ${status.str}, resolved_by = ${resolvedBy.value}, resolved_at = $resolvedAt
          WHERE complaint_id = ${id.value}
        """.update.run.void
        runDoobie(query)
