package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.circe.jsonb.implicits.*
import doobie.postgres.implicits.*
import io.circe.Json
import io.circe.syntax.*

import java.time.Instant

import ru.tpu.project.core.algebra.repository.project.ProjectProposalRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.proposal.ProjectUpdateProposal
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.proposal.ProposalStatus
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.project.UpdateProjectRequest

object ProjectProposalDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): ProjectProposalRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    type ProposalRow = (String, String, Int, Json, String, Option[Int], Option[String], Instant, Option[Instant])

    given proposalRead: Read[ProjectUpdateProposal] =
      Read[ProposalRow].map { case (propId, pId, aId, patchJson, statusStr, modIdOpt, commentOpt, createdAt, reviewedAtOpt) =>
        val patch = patchJson.as[UpdateProjectRequest].fold(
          err => throw new RuntimeException(s"Corrupted patch_data in proposal $propId: ${err.getMessage}"),
          identity
        )
        ProjectUpdateProposal(
          id = ProposalId.unsafe(propId),
          projectId = ProjectId.unsafe(pId),
          authorId = UserId(aId),
          patch = patch,
          status = ProposalStatus.fromString(statusStr).getOrElse(ProposalStatus.Pending),
          moderatorId = modIdOpt.map(UserId(_)),
          moderatorComment = commentOpt,
          createdAt = createdAt,
          reviewedAt = reviewedAtOpt
        )
      }

    new ProjectProposalRepository[F]:
      override def createOrUpdatePending(proposal: ProjectUpdateProposal): EitherT[F, RepositoryError, ProposalId] =
        val patchJson = proposal.patch.asJson
        val query = sql"""
          INSERT INTO project_update_proposals (
            proposal_id, project_id, author_id, patch_data, status, created_at
          ) VALUES (
            ${proposal.id.value},
            ${proposal.projectId.value},
            ${proposal.authorId.value},
            $patchJson,
            ${proposal.status.str},
            ${proposal.createdAt}
          )
          ON CONFLICT (project_id) WHERE status = 'Pending'
          DO UPDATE SET
            patch_data = EXCLUDED.patch_data,
            created_at = EXCLUDED.created_at
          RETURNING proposal_id
        """.query[String].unique.map(ProposalId.unsafe)

        runDoobie(query)

      override def findPendingByProject(projectId: ProjectId): EitherT[F, RepositoryError, Option[ProjectUpdateProposal]] =
        val query = sql"""
          SELECT proposal_id, project_id, author_id, patch_data, status,
                 moderator_id, moderator_comment, created_at, reviewed_at
          FROM project_update_proposals
          WHERE project_id = ${projectId.value} AND status = 'Pending'
        """.query[ProjectUpdateProposal].option

        runDoobie(query)

      override def findById(id: ProposalId): EitherT[F, RepositoryError, Option[ProjectUpdateProposal]] =
        val query = sql"""
          SELECT proposal_id, project_id, author_id, patch_data, status,
                 moderator_id, moderator_comment, created_at, reviewed_at
          FROM project_update_proposals
          WHERE proposal_id = ${id.value}
        """.query[ProjectUpdateProposal].option

        runDoobie(query)

      override def listPending(offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectUpdateProposal], Long)] =
        val fetchRows = sql"""
          SELECT proposal_id, project_id, author_id, patch_data, status,
                 moderator_id, moderator_comment, created_at, reviewed_at
          FROM project_update_proposals
          WHERE status = 'Pending'
          ORDER BY created_at ASC
          LIMIT $limit OFFSET $offset
        """.query[ProjectUpdateProposal].to[List]

        val countQuery = sql"""
          SELECT COUNT(*)
          FROM project_update_proposals
          WHERE status = 'Pending'
        """.query[Long].unique

        val combined =
          for
            proposals <- fetchRows
            total <- countQuery
          yield (proposals, total)

        runDoobie(combined)

      override def updateStatus(
        id: ProposalId,
        status: ProposalStatus,
        moderatorId: UserId,
        comment: Option[SafeString[0, 1023]],
        reviewedAt: Instant
      ): EitherT[F, RepositoryError, Unit] =
        applyReview(id, status, moderatorId, comment, reviewedAt, None)

      override def applyReview(
        proposalId: ProposalId,
        status: ProposalStatus,
        moderatorId: UserId,
        comment: Option[SafeString[0, 1023]],
        reviewedAt: Instant,
        projectUpdate: Option[(ProjectId, DtoProjectUpdate)]
      ): EitherT[F, RepositoryError, Unit] =
        val tx: ConnectionIO[Either[RepositoryError, Unit]] =
          for
            statusOpt <- sql"""
              SELECT status FROM project_update_proposals
              WHERE proposal_id = ${proposalId.value}
              FOR UPDATE
            """.query[String].option
            res <- statusOpt match
              case None =>
                (Left(RepositoryError.NotFound("PROPOSAL_NOT_FOUND", "Proposal not found")): Either[RepositoryError, Unit]).pure[ConnectionIO]
              case Some(s) if s != "Pending" =>
                (Left(RepositoryError.Conflict("INVALID_PROPOSAL_STATUS", s"Proposal is already in status $s")): Either[RepositoryError, Unit]).pure[ConnectionIO]
              case Some(_) =>
                for
                  _ <- projectUpdate match
                    case None => ().pure[ConnectionIO]
                    case Some((pId, dto)) => ProjectDoobie.updateProjectAggregatedTx(pId, dto)
                  _ <- sql"""
                    UPDATE project_update_proposals
                    SET status = ${status.str},
                        moderator_id = ${moderatorId.value},
                        moderator_comment = $comment,
                        reviewed_at = $reviewedAt
                    WHERE proposal_id = ${proposalId.value}
                  """.update.run
                yield Right(())
          yield res

        runDoobie(tx).subflatMap(identity)

      override def deletePending(projectId: ProjectId): EitherT[F, RepositoryError, Boolean] =
        val query = sql"""
          DELETE FROM project_update_proposals
          WHERE project_id = ${projectId.value} AND status = 'Pending'
        """.update.run.map(_ > 0)

        runDoobie(query)
