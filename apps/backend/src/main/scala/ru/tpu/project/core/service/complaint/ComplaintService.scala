package ru.tpu.project.core.service.complaint

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.complaint.ComplaintRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.complaint.*
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability

trait ComplaintService[F[_]]:
  def fileComplaint(reporterId: UserId, targetUserId: UserId, reason: String): EitherT[F, AppError, ComplaintId]
  def getPendingComplaints(moderatorId: UserId, offset: Int, limit: Int): EitherT[F, AppError, (List[Complaint], Long)]
  def resolveComplaint(moderatorId: UserId, complaintId: ComplaintId, status: ComplaintStatus): EitherT[F, AppError, Unit]

object ComplaintService:
  def impl[F[_]: Async](
    complaintRepo: ComplaintRepository[F],
    userRepo: UserRepository[F]
  ): ComplaintService[F] = new ComplaintService[F]:

    override def fileComplaint(reporterId: UserId, targetUserId: UserId, reason: String): EitherT[F, AppError, ComplaintId] =
      for {
        _ <- userRepo.find(targetUserId).leftMap(identity).subflatMap:
          case Some(_) => Right(())
          case None => Left(RepositoryError.NotFound("TARGET_USER_NOT_FOUND", "Target user not found"))
        now <- EitherT.right(Async[F].delay(Instant.now()))
        id <- complaintRepo.create(reporterId, targetUserId, reason, now).leftMap(identity).leftWiden[AppError]
      } yield id

    override def getPendingComplaints(moderatorId: UserId, offset: Int, limit: Int): EitherT[F, AppError, (List[Complaint], Long)] =
      for {
        modUser <- userRepo.find(moderatorId).leftMap(identity).subflatMap:
          case Some(u) => Right(u)
          case None => Left(RepositoryError.NotFound("USER_NOT_FOUND", "User not found"))
        _ <- EitherT.cond[F](
          modUser.capabilities.contains(UserCapability.CanManageUserComplaints),
          (),
          AccessError.Forbidden("INSUFFICIENT_CAPABILITY", "Requires CanManageUserComplaints capability")
        )
        res <- complaintRepo.findPending(offset, limit).leftMap(identity).leftWiden[AppError]
      } yield res

    override def resolveComplaint(moderatorId: UserId, complaintId: ComplaintId, status: ComplaintStatus): EitherT[F, AppError, Unit] =
      for {
        modUser <- userRepo.find(moderatorId).leftMap(identity).subflatMap:
          case Some(u) => Right(u)
          case None => Left(RepositoryError.NotFound("USER_NOT_FOUND", "User not found"))
        _ <- EitherT.cond[F](
          modUser.capabilities.contains(UserCapability.CanManageUserComplaints),
          (),
          AccessError.Forbidden("INSUFFICIENT_CAPABILITY", "Requires CanManageUserComplaints capability")
        )
        now <- EitherT.right(Async[F].delay(Instant.now()))
        _ <- complaintRepo.updateStatus(complaintId, status, moderatorId, now).leftMap(identity).leftWiden[AppError]
      } yield ()
