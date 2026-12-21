package ru.tpu.project.core.algebra.repository.complaint

import cats.data.EitherT

import java.time.Instant

import ru.tpu.project.core.domain.complaint.*
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId

trait ComplaintRepository[F[_]]:
  def create(reporterId: UserId, targetUserId: UserId, reason: String, now: Instant): EitherT[F, RepositoryError, ComplaintId]
  def find(id: ComplaintId): EitherT[F, RepositoryError, Option[Complaint]]
  def findPending(offset: Int, limit: Int): EitherT[F, RepositoryError, (List[Complaint], Long)]
  def updateStatus(id: ComplaintId, status: ComplaintStatus, resolvedBy: UserId, resolvedAt: Instant): EitherT[F, RepositoryError, Unit]
