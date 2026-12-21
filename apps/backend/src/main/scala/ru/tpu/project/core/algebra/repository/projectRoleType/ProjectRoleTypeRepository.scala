package ru.tpu.project.core.algebra.repository.projectRoleType

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

trait ProjectRoleTypeRepository[F[_]]:

  def update(updatedRoleType: ProjectRoleType): EitherT[F, RepositoryError, Unit]

  def findAll(): EitherT[F, RepositoryError, List[ProjectRoleType]]

  def delete(id: ProjectRoleTypeId): EitherT[F, RepositoryError, Unit]

  def create(newRoleType: ProjectRoleType): EitherT[F, RepositoryError, ProjectRoleType]
