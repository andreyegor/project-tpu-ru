package ru.tpu.project.core.domain.project.proposal

import java.time.Instant

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.project.UpdateProjectRequest

case class ProjectUpdateProposal(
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
