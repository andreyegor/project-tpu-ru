package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.effect.Async
import cats.effect.Clock
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.algebra.repository.project.ProjectProposalRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.proposal.ProjectUpdateProposal
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.proposal.ProposalStatus
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

trait ProposalService[F[_]]:
  def submitProposal(userId: UserId, projectId: ProjectId, req: UpdateProjectRequest): EitherT[F, AppError, Unit]
  def hasPendingProposal(projectId: ProjectId): EitherT[F, AppError, Boolean]
  def listPendingProposals(callerId: UserId, offset: Int, limit: Int): EitherT[F, AppError, ProposalListResponse]
  def getProjectProposal(callerId: UserId, projectId: ProjectId): EitherT[F, AppError, ProposalResponse]
  def cancelMyProposal(callerId: UserId, projectId: ProjectId): EitherT[F, AppError, Unit]
  def reviewProposal(moderatorId: UserId, proposalId: ProposalId, req: ReviewProposalRequest): EitherT[F, AppError, Unit]

object ProposalService:
  def impl[F[_]: Async](
    proposalRepo: ProjectProposalRepository[F],
    projectRepo: ProjectRepository[F],
    platformRepo: PlatformRepository[F],
    checkCapabilities: CheckCapabilities[F],
    searchClient: ProjectSearchClient[F]
  )(using Logger[F]
  ): ProposalService[F] =
    new ProposalService[F]:

      private def logIndex[E <: AppError](action: String, projectId: ProjectId)(eff: F[Either[E, Unit]]): F[Unit] =
        eff.flatMap {
          case Right(_) => Async[F].unit
          case Left(e) => Logger[F].error(s"$action failed for project ${projectId.value}: ${e.code} ${e.msg}")
        }.handleErrorWith(e => Logger[F].error(e)(s"$action failed for project ${projectId.value}"))

      private def reindex(p: ru.tpu.project.core.domain.project.Project): F[Unit] =
        logIndex("Project re-index", p.id)(ProjectIndexer.index(projectRepo, searchClient, p).value)

      override def submitProposal(userId: UserId, projectId: ProjectId, req: UpdateProjectRequest): EitherT[F, AppError, Unit] =
        for {
          existingProjectOpt <- projectRepo.find(projectId).leftWiden[AppError]
          existingProject <- EitherT.fromOption[F](
            existingProjectOpt,
            RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project not found"): AppError
          )
          _ <- ProjectUpdateReconciler.buildUpdateDto(projectRepo, platformRepo, existingProject, req)
          now <- EitherT.liftF(Clock[F].realTimeInstant)
          proposal = ProjectUpdateProposal(
            id = ProposalId.random,
            projectId = projectId,
            authorId = userId,
            patch = req,
            status = ProposalStatus.Pending,
            moderatorId = None,
            moderatorComment = None,
            createdAt = now,
            reviewedAt = None
          )
          _ <- proposalRepo.createOrUpdatePending(proposal).leftWiden[AppError]
        } yield ()

      override def hasPendingProposal(projectId: ProjectId): EitherT[F, AppError, Boolean] =
        proposalRepo.findPendingByProject(projectId).leftWiden[AppError].map(_.isDefined)

      override def listPendingProposals(callerId: UserId, offset: Int, limit: Int): EitherT[F, AppError, ProposalListResponse] =
        for {
          _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanReviewProjects))
          (proposals, total) <- proposalRepo.listPending(offset, limit).leftWiden[AppError]
        } yield
          ProposalListResponse(
            items = proposals.map(ProposalResponse.fromDomain),
            total = total,
            offset = offset,
            limit = limit
          )

      override def getProjectProposal(callerId: UserId, projectId: ProjectId): EitherT[F, AppError, ProposalResponse] =
        for {
          caps <- checkCapabilities.find(callerId)
          canReview = caps.contains(UserCapability.CanReviewProjects)

          projectOpt <- projectRepo.find(projectId).leftWiden[AppError]
          project <- EitherT.fromOption[F](
            projectOpt,
            RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project not found"): AppError
          )

          _ <- EitherT.cond[F](
            canReview || project.ownerId == callerId,
            (),
            AccessError.Forbidden("ACCESS_DENIED", "You do not have permission to view proposals for this project"): AppError
          )

          proposalOpt <- proposalRepo.findPendingByProject(projectId).leftWiden[AppError]
          proposal <- EitherT.fromOption[F](
            proposalOpt,
            RepositoryError.NotFound("PROPOSAL_NOT_FOUND", "No pending proposal found for project"): AppError
          )
        } yield ProposalResponse.fromDomain(proposal)

      override def cancelMyProposal(callerId: UserId, projectId: ProjectId): EitherT[F, AppError, Unit] =
        for {
          projectOpt <- projectRepo.find(projectId).leftWiden[AppError]
          project <- EitherT.fromOption[F](
            projectOpt,
            RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project not found"): AppError
          )

          _ <- EitherT.cond[F](
            project.ownerId == callerId,
            (),
            AccessError.Forbidden("ACCESS_DENIED", "You can only cancel proposals for your own projects"): AppError
          )

          deleted <- proposalRepo.deletePending(projectId).leftWiden[AppError]
          _ <- EitherT.cond[F](
            deleted,
            (),
            RepositoryError.NotFound("PROPOSAL_NOT_FOUND", "No pending proposal found to cancel"): AppError
          )
        } yield ()

      override def reviewProposal(
        moderatorId: UserId,
        proposalId: ProposalId,
        req: ReviewProposalRequest
      ): EitherT[F, AppError, Unit] =
        for {
          _ <- checkCapabilities.subsetOrError(moderatorId, Set(UserCapability.CanReviewProjects))

          _ <- req.verdict match
            case ProposalStatus.Approved => EitherT.pure[F, AppError](())
            case ProposalStatus.Rejected =>
              EitherT.cond[F](
                req.comment.exists(_.value.trim.nonEmpty),
                (),
                ValidationError.Invalid("COMMENT_REQUIRED", "Comment is required when rejecting a proposal"): AppError
              )
            case ProposalStatus.Pending =>
              EitherT.leftT[F, Unit](ValidationError.Invalid("INVALID_VERDICT", "Verdict must be Approved or Rejected"): AppError)

          proposalOpt <- proposalRepo.findById(proposalId).leftWiden[AppError]
          proposal <- EitherT.fromOption[F](
            proposalOpt,
            RepositoryError.NotFound("PROPOSAL_NOT_FOUND", "Proposal not found"): AppError
          )

          _ <- EitherT.cond[F](
            proposal.status == ProposalStatus.Pending,
            (),
            ValidationError.Invalid("INVALID_PROPOSAL_STATUS", s"Proposal is already in status ${proposal.status.str}"): AppError
          )

          projectOpt <- projectRepo.find(proposal.projectId).leftWiden[AppError]
          project <- EitherT.fromOption[F](
            projectOpt,
            RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project not found"): AppError
          )

          now <- EitherT.liftF(Clock[F].realTimeInstant)

          _ <- req.verdict match
            case ProposalStatus.Approved =>
              for
                _ <- project.status match
                  case ProjectStatus.Completed | ProjectStatus.NotImplemented | ProjectStatus.Rejected =>
                    EitherT.leftT[F, Unit](ValidationError.Invalid("INVALID_PROJECT_STATUS", s"Cannot apply proposal to project in status ${project.status}"): AppError)
                  case _ => EitherT.pure[F, AppError](())

                updateDto <- ProjectUpdateReconciler.buildUpdateDto(projectRepo, platformRepo, project, proposal.patch)
                _ <- proposalRepo.applyReview(
                  proposalId,
                  ProposalStatus.Approved,
                  moderatorId,
                  req.comment,
                  now,
                  Some((proposal.projectId, updateDto))
                ).leftMap:
                  case RepositoryError.Conflict("INVALID_PROPOSAL_STATUS", msg) =>
                    ValidationError.Invalid("INVALID_PROPOSAL_STATUS", msg): AppError
                  case err => err: AppError
                freshProjectOpt <- projectRepo.find(proposal.projectId).leftWiden[AppError]
                freshProject <- EitherT.fromOption[F](
                  freshProjectOpt,
                  RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project not found"): AppError
                )
                _ <- EitherT.liftF(reindex(freshProject))
              yield ()

            case ProposalStatus.Rejected =>
              proposalRepo.applyReview(
                proposalId,
                ProposalStatus.Rejected,
                moderatorId,
                req.comment,
                now,
                None
              ).leftMap:
                case RepositoryError.Conflict("INVALID_PROPOSAL_STATUS", msg) =>
                  ValidationError.Invalid("INVALID_PROPOSAL_STATUS", msg): AppError
                case err => err: AppError

            case ProposalStatus.Pending =>
              EitherT.leftT[F, Unit](ValidationError.Invalid("INVALID_VERDICT", "Verdict must be Approved or Rejected"): AppError)
        } yield ()
