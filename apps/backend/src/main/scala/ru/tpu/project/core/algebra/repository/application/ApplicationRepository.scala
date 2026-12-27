package ru.tpu.project.core.algebra.repository.application

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.ApplicationDecision
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.UserId

case class PendingRoleApplications(count: Int, isAppliedByMe: Boolean, hasPendingInvitation: Boolean)

trait ApplicationRepository[F[_]]:
  def submit(application: ProjectRoleApplication): EitherT[F, RepositoryError, ApplicationDecision]

  def createInvitation(application: ProjectRoleApplication): EitherT[F, RepositoryError, Unit]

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

  def pendingByRole(
    projectId: ProjectId,
    callerId: Option[UserId]
  ): EitherT[F, RepositoryError, Map[ProjectRoleId, PendingRoleApplications]]

  def isAcceptedInOtherProject(userId: UserId, excludeProjectId: ProjectId): EitherT[F, RepositoryError, Boolean]
