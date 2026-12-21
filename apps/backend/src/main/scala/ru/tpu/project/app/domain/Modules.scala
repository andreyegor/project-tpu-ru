package ru.tpu.project.app.domain

import ru.tpu.project.*
import ru.tpu.project.core.*
import ru.tpu.project.core.algebra.repository.oauthSession.OauthSessionRepository
import ru.tpu.project.core.algebra.repository.session.SessionRepository

final case class Modules[F[_]](
  tokensBuilder: algebra.crypto.TokensBuilder[F],
  authServise: service.auth.AuthService[F],
  userService: service.user.UserService[F],
  projectService: service.project.ProjectService[F],
  proposalService: service.project.ProposalService[F],
  projectDraftService: service.project.ProjectDraftService[F],
  applicationService: service.application.ApplicationService[F],
  partnerService: service.partner.PartnerService[F],
  skillsService: service.skill.SkillsService[F],
  checkpointService: service.checkpoint.CheckpointService[F],
  tagsService: service.tag.TagService[F],
  tagGroupService: service.tag.TagGroupService[F],
  platformService: service.platform.PlatformService[F],
  projectRoleTypeService: service.projectRoleType.ProjectRoleTypeService[F],
  sprintService: service.sprint.SprintService[F],
  timesheetService: service.timesheet.TimesheetService[F],
  scoreService: service.score.ScoreService[F],
  complaintService: service.complaint.ComplaintService[F],
  securityCookiesProvider: algebra.http.SecurityCookiesProvider,
  oauthSessionRepo: algebra.repository.oauthSession.OauthSessionRepository[F],
  userRepo: algebra.repository.user.UserRepository[F],
  sessionRepo: algebra.repository.session.SessionRepository[F],
  uniApiClient: algebra.client.university.UniversityApi[F],
  tokenEncryptor: algebra.crypto.TokenEncryptor,
  projectSearchClient: algebra.client.search.ProjectSearchClient[F],
  projectRepo: algebra.repository.project.ProjectRepository[F],
  sprintRepo: algebra.repository.sprint.SprintRepository[F],
  fileStorage: algebra.storage.FileStorage[F],
  embeddingClient: algebra.client.embedding.EmbeddingClient[F],
  publicBaseUrl: String
)
