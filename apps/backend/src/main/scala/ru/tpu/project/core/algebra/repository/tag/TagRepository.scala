package ru.tpu.project.core.algebra.repository.tag

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId

trait TagRepository[F[_]]:
  def findAll: EitherT[F, RepositoryError, List[ProjectTag]]

  def findById(id: ProjectTagId): EitherT[F, RepositoryError, Option[ProjectTag]]

  def create(tag: ProjectTag): EitherT[F, RepositoryError, Int]

  def update(tag: ProjectTag): EitherT[F, RepositoryError, Int]

  def delete(id: ProjectTagId): EitherT[F, RepositoryError, Int]
