package ru.tpu.project.core.algebra.repository.project

import cats.data.EitherT
import cats.data.NonEmptyList

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.CustomerRef
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.user.UserId

trait ProjectRepository[F[_]]:
  def customerExists(customer: CustomerRef): EitherT[F, RepositoryError, Boolean]

  def create(project: CreateProjectPayload): EitherT[F, RepositoryError, Unit]

  def find(id: ProjectId): EitherT[F, RepositoryError, Option[Project]]

  def findTeam(id: ProjectId): EitherT[F, RepositoryError, List[UserId]]

  def removeTeamMember(
    projectId: ProjectId,
    userId: UserId,
    initiatedBy: UserId,
    reason: Option[String]
  ): EitherT[F, RepositoryError, Int] = ???

  def findMany(ids: List[ProjectId]): EitherT[F, RepositoryError, List[Project]]

  def findActiveIds(ids: List[ProjectId])(using cats.Functor[F]): EitherT[F, RepositoryError, Set[ProjectId]] =
    findMany(ids).map(_.map(_.id).toSet)

  def findAllIds(): EitherT[F, RepositoryError, List[ProjectId]]

  def findAllStatusSnapshots(statuses: NonEmptyList[ProjectStatus]): EitherT[F, RepositoryError, List[ProjectStatusSnapshot]] = ???

  def delete(id: ProjectId): EitherT[F, RepositoryError, Unit]

  def updateProjectAggregated(
    projectId: ProjectId,
    updateDto: DtoProjectUpdate
  ): EitherT[F, RepositoryError, Unit]

  def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]): EitherT[F, RepositoryError, Set[ProjectRoleId]]

  def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]): EitherT[F, RepositoryError, Map[ProjectRoleId, Int]]

  def startOrMarkNotImplemented(id: ProjectId): EitherT[F, RepositoryError, Unit]

  def updateStatus(
    id: ProjectId,
    expected: ProjectStatus,
    status: ProjectStatus,
    actor: Option[UserId],
    approvedAt: Option[java.time.Instant],
    comment: Option[String]
  ): EitherT[F, RepositoryError, Unit]

  def findModeratorComment(id: ProjectId): EitherT[F, RepositoryError, Option[SafeString[0, 1023]]]

  def updatePromoted(id: ProjectId, isPromoted: Boolean): EitherT[F, RepositoryError, Unit]

  def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId): EitherT[F, RepositoryError, (ownerId: UserId, projectId: ProjectId, status: ProjectStatus, projectType: ProjectType)]

  def hasFreeSpots(roleId: ProjectRoleId): EitherT[F, RepositoryError, Boolean]

  def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)]

  def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)]

  def findVectors(projectIds: List[ProjectId]): EitherT[F, RepositoryError, List[(projectId: ProjectId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]]

  def findOutdatedIds(limit: Int): EitherT[F, RepositoryError, List[ProjectId]]

  def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[F, RepositoryError, Unit]
