package ru.tpu.project.core.algebra.repository.application

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.UserId

trait ApplicationRepository[F[_]]:
  def create(application: ProjectRoleApplication): EitherT[F, RepositoryError, Unit]

  def findById(id: ProjectRoleApplicationId): EitherT[F, RepositoryError, Option[ProjectRoleApplication]]

  def findAsStudent(
    userId: UserId,
    applicationType: Option[ProjectRoleApplicationType],
    status: Option[ProjectRoleApplicationStatus],
    projectId: Option[ProjectId],
    offset: Int,
    limit: Int
  ): EitherT[F, RepositoryError, FindUserApplicationsResult]

  def findAsOwner(
    ownerId: UserId,
    applicationType: Option[ProjectRoleApplicationType],
    status: Option[ProjectRoleApplicationStatus],
    projectId: Option[ProjectId],
    offset: Int,
    limit: Int
  ): EitherT[F, RepositoryError, FindUserApplicationsResult]

  def updateStatus(
    id: ProjectRoleApplicationId,
    status: ProjectRoleApplicationStatus
  ): EitherT[F, RepositoryError, Unit]

  def approve(
    applicationId: ProjectRoleApplicationId,
    studentId: UserId,
    roleId: ProjectRoleId
  ): EitherT[F, RepositoryError, (approved: Boolean, hasFreeSpots: Boolean)]

  def closePendingForRole(
    roleId: ProjectRoleId
  ): EitherT[F, RepositoryError, Unit]

  def findProjectIdsByApplicant(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)]

  def findAllAppliedProjectIds(userId: UserId): EitherT[F, RepositoryError, List[ProjectId]]

  def countApplicantsByRole(projectId: ProjectId): EitherT[F, RepositoryError, Map[ProjectRoleId, Int]]

  def countApplicantsByRoles(projectIds: List[ProjectId]): EitherT[F, RepositoryError, Map[ProjectRoleId, Int]]

  def findAppliedRoleIds(userId: UserId, projectId: ProjectId): EitherT[F, RepositoryError, Set[ProjectRoleId]]

  def isAcceptedInOtherProject(userId: UserId, excludeProjectId: ProjectId): EitherT[F, RepositoryError, Boolean]

  def countPendingApplications(userId: UserId): EitherT[F, RepositoryError, Int]

  def countPendingApplicationsInProject(userId: UserId, projectId: ProjectId): EitherT[F, RepositoryError, Int]

  def hasPendingApplicationForRole(
    userId: UserId,
    roleId: ProjectRoleId,
    applicationType: ProjectRoleApplicationType
  ): EitherT[F, RepositoryError, Boolean]
