package ru.tpu.project.core.domain.project

import java.time.Instant

import ru.tpu.project.core.domain.partner.ProjectCustomer
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRole
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.user.UserId

trait Project:
  def id: ProjectId
  def ownerId: UserId
  def partner: ProjectCustomer
  def status: ProjectStatus
  def checkpoints: ProjectCheckpoints
  def customCheckpoints: List[ProjectCheckpoint]
  def roles: Set[ProjectRole]
  def primaryTag: ProjectTag
  def tags: Set[ProjectTag]
  def meta: ProjectMeta
  def prdMeta: ProjectPrdMeta
  def repository: List[ProjectPlatformLink]
  def taskTracker: List[ProjectPlatformLink]
  def otherPlatforms: List[ProjectPlatformLink]
  def createdAt: Instant
  def editedAt: Option[Instant]
  def approvedAt: Option[Instant]
  def isPromoted: Boolean

case class StudyProject(
  id: ProjectId,
  ownerId: UserId,
  partner: ProjectCustomer,
  status: ProjectStatus,
  checkpoints: ProjectCheckpoints,
  customCheckpoints: List[ProjectCheckpoint],
  roles: Set[ProjectRole],
  primaryTag: ProjectTag,
  tags: Set[ProjectTag],
  meta: ProjectMeta,
  prdMeta: StudyPrdMeta,
  repository: List[ProjectPlatformLink],
  taskTracker: List[ProjectPlatformLink],
  otherPlatforms: List[ProjectPlatformLink],
  createdAt: Instant,
  editedAt: Option[Instant],
  approvedAt: Option[Instant],
  isPromoted: Boolean = false
) extends Project

case class CaseProject(
  id: ProjectId,
  ownerId: UserId,
  partner: ProjectCustomer,
  status: ProjectStatus,
  checkpoints: ProjectCheckpoints,
  customCheckpoints: List[ProjectCheckpoint],
  roles: Set[ProjectRole],
  primaryTag: ProjectTag,
  tags: Set[ProjectTag],
  meta: ProjectMeta,
  prdMeta: CasePrdMeta,
  repository: List[ProjectPlatformLink],
  taskTracker: List[ProjectPlatformLink],
  otherPlatforms: List[ProjectPlatformLink],
  createdAt: Instant,
  editedAt: Option[Instant],
  approvedAt: Option[Instant],
  isPromoted: Boolean = false
) extends Project

case class RealProject(
  id: ProjectId,
  ownerId: UserId,
  partner: ProjectCustomer,
  status: ProjectStatus,
  checkpoints: ProjectCheckpoints,
  customCheckpoints: List[ProjectCheckpoint],
  roles: Set[ProjectRole],
  primaryTag: ProjectTag,
  tags: Set[ProjectTag],
  meta: ProjectMeta,
  prdMeta: RealPrdMeta,
  repository: List[ProjectPlatformLink],
  taskTracker: List[ProjectPlatformLink],
  otherPlatforms: List[ProjectPlatformLink],
  createdAt: Instant,
  editedAt: Option[Instant],
  approvedAt: Option[Instant],
  isPromoted: Boolean = false
) extends Project
