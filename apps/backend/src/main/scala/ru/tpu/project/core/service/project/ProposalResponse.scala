package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import java.time.Instant

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.proposal.ProjectUpdateProposal
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.proposal.ProposalStatus
import ru.tpu.project.core.domain.user.UserId

case class ProposalResponse(
  id: ProposalId,
  projectId: ProjectId,
  authorId: UserId,
  patch: UpdateProjectRequest,
  status: ProposalStatus,
  moderatorId: Option[UserId],
  moderatorComment: Option[String],
  createdAt: Instant,
  reviewedAt: Option[Instant]
)

object ProposalResponse:
  def fromDomain(p: ProjectUpdateProposal): ProposalResponse =
    ProposalResponse(
      id = p.id,
      projectId = p.projectId,
      authorId = p.authorId,
      patch = p.patch,
      status = p.status,
      moderatorId = p.moderatorId,
      moderatorComment = p.moderatorComment,
      createdAt = p.createdAt,
      reviewedAt = p.reviewedAt
    )

  given Decoder[ProposalResponse] = deriveDecoder
  given Encoder[ProposalResponse] = deriveEncoder
  given Schema[ProposalResponse] = Schema.derived

case class ProposalListResponse(
  items: List[ProposalResponse],
  total: Long,
  offset: Int,
  limit: Int
)

object ProposalListResponse:
  given Decoder[ProposalListResponse] = deriveDecoder
  given Encoder[ProposalListResponse] = deriveEncoder
  given Schema[ProposalListResponse] = Schema.derived
