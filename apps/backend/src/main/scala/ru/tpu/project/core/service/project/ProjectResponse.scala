package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.Json
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.algebra.repository.application.PendingRoleApplications
import ru.tpu.project.core.domain.partner.ProjectCustomer
import ru.tpu.project.core.domain.project.CasePrdMeta
import ru.tpu.project.core.domain.project.CaseProject
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectMeta
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.RealPrdMeta
import ru.tpu.project.core.domain.project.RealProject
import ru.tpu.project.core.domain.project.StudyPrdMeta
import ru.tpu.project.core.domain.project.StudyProject
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.user.UserId

sealed trait ProjectResponse:
  def id: ProjectId
  def ownerId: UserId
  def partner: ProjectCustomer
  def status: ProjectStatus
  def checkpoints: ProjectCheckpoints
  def customCheckpoints: List[ProjectCheckpoint]
  def roles: Set[ProjectRoleView]
  def primaryTag: ProjectTag
  def tags: Set[ProjectTag]
  def meta: ProjectMeta
  def repository: List[ProjectPlatformLink]
  def taskTracker: List[ProjectPlatformLink]
  def otherPlatforms: List[ProjectPlatformLink]
  def isPromoted: Boolean
  def isLikedByMe: Option[Boolean]
  def hasPendingProposal: Option[Boolean]

object ProjectResponse:
  case class StudyProjectResponse(
    id: ProjectId,
    ownerId: UserId,
    partner: ProjectCustomer,
    status: ProjectStatus,
    meta: ProjectMeta,
    checkpoints: ProjectCheckpoints,
    customCheckpoints: List[ProjectCheckpoint],
    roles: Set[ProjectRoleView],
    primaryTag: ProjectTag,
    tags: Set[ProjectTag],
    prdMeta: StudyPrdMeta,
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink],
    isPromoted: Boolean,
    isLikedByMe: Option[Boolean],
    hasPendingProposal: Option[Boolean] = None
  ) extends ProjectResponse
  case class CaseProjectResponse(
    id: ProjectId,
    ownerId: UserId,
    partner: ProjectCustomer,
    status: ProjectStatus,
    meta: ProjectMeta,
    checkpoints: ProjectCheckpoints,
    customCheckpoints: List[ProjectCheckpoint],
    roles: Set[ProjectRoleView],
    primaryTag: ProjectTag,
    tags: Set[ProjectTag],
    prdMeta: CasePrdMeta,
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink],
    isPromoted: Boolean,
    isLikedByMe: Option[Boolean],
    hasPendingProposal: Option[Boolean] = None
  ) extends ProjectResponse
  case class RealProjectResponse(
    id: ProjectId,
    ownerId: UserId,
    partner: ProjectCustomer,
    status: ProjectStatus,
    meta: ProjectMeta,
    checkpoints: ProjectCheckpoints,
    customCheckpoints: List[ProjectCheckpoint],
    roles: Set[ProjectRoleView],
    primaryTag: ProjectTag,
    tags: Set[ProjectTag],
    prdMeta: RealPrdMeta,
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink],
    isPromoted: Boolean,
    isLikedByMe: Option[Boolean],
    hasPendingProposal: Option[Boolean] = None
  ) extends ProjectResponse
  given Encoder[StudyProjectResponse] = deriveEncoder
  given Decoder[StudyProjectResponse] = deriveDecoder
  given Encoder[CaseProjectResponse] = deriveEncoder
  given Decoder[CaseProjectResponse] = deriveDecoder

  given Encoder[RealProjectResponse] = deriveEncoder
  given Decoder[RealProjectResponse] = deriveDecoder

  given Encoder[ProjectResponse] = Encoder.instance:
    case s: StudyProjectResponse =>
      summon[Encoder[StudyProjectResponse]].apply(s)
        .deepMerge(Json.obj("type" -> Json.fromString("Study")))
    case c: CaseProjectResponse =>
      summon[Encoder[CaseProjectResponse]].apply(c)
        .deepMerge(Json.obj("type" -> Json.fromString("Case")))
    case r: RealProjectResponse =>
      summon[Encoder[RealProjectResponse]].apply(r)
        .deepMerge(Json.obj("type" -> Json.fromString("Real")))

  def fromProject(
    p: Project,
    isLikedByMe: Option[Boolean] = None,
    pendingByRole: Map[ProjectRoleId, PendingRoleApplications] = Map.empty,
    callerIsAuthenticated: Boolean = false,
    roleRelevance: Map[ProjectRoleId, Double] = Map.empty,
    hasPendingProposal: Option[Boolean] = None
  ): ProjectResponse =
    def toView(role: ru.tpu.project.core.domain.project.role.ProjectRole) =
      val pending = pendingByRole.get(role.roleId)
      ProjectRoleView.fromRole(
        role,
        count = pending.fold(0)(_.count),
        isApplied = Option.when(callerIsAuthenticated)(pending.exists(_.isAppliedByMe)),
        hasPendingInvitation = Option.when(callerIsAuthenticated)(pending.exists(_.hasPendingInvitation)),
        relevance = roleRelevance.getOrElse(role.roleId, 0.0)
      )
    p match
      case s: StudyProject =>
        StudyProjectResponse(s.id, s.ownerId, p.partner, s.status, s.meta, s.checkpoints, s.customCheckpoints, s.roles.map(toView), s.primaryTag, s.tags, s.prdMeta, s.repository, s.taskTracker, s.otherPlatforms, s.isPromoted, isLikedByMe, hasPendingProposal)
      case c: CaseProject =>
        CaseProjectResponse(c.id, c.ownerId, p.partner, c.status, c.meta, c.checkpoints, c.customCheckpoints, c.roles.map(toView), c.primaryTag, c.tags, c.prdMeta, c.repository, c.taskTracker, c.otherPlatforms, c.isPromoted, isLikedByMe, hasPendingProposal)
      case r: RealProject =>
        RealProjectResponse(r.id, r.ownerId, p.partner, r.status, r.meta, r.checkpoints, r.customCheckpoints, r.roles.map(toView), r.primaryTag, r.tags, r.prdMeta, r.repository, r.taskTracker, r.otherPlatforms, r.isPromoted, isLikedByMe, hasPendingProposal)

  given Decoder[ProjectResponse] =
    summon[Decoder[StudyProjectResponse]].map(identity[ProjectResponse])
      .or(summon[Decoder[CaseProjectResponse]].map(identity[ProjectResponse]))
      .or(summon[Decoder[RealProjectResponse]].map(identity[ProjectResponse]))

  given Schema[ProjectResponse] = Schema.derived
