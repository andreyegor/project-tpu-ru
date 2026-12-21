package ru.tpu.project.core.algebra.repository.tag

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.TagGroup
import ru.tpu.project.core.domain.project.tag.TagGroupId

trait TagGroupRepository[F[_]]:
  def findAll: EitherT[F, RepositoryError, List[TagGroup]]

  def findById(id: TagGroupId): EitherT[F, RepositoryError, Option[TagGroup]]

  def create(group: TagGroup): EitherT[F, RepositoryError, Int]

  def update(group: TagGroup): EitherT[F, RepositoryError, Int]

  def delete(id: TagGroupId): EitherT[F, RepositoryError, Int]
