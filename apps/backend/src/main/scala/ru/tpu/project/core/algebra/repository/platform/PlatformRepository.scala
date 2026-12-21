package ru.tpu.project.core.algebra.repository.platform

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId

trait PlatformRepository[F[_]]:
  def findAll: EitherT[F, RepositoryError, List[Platform]]

  def findByCategory(category: PlatformCategory): EitherT[F, RepositoryError, List[Platform]]

  def findById(id: PlatformId): EitherT[F, RepositoryError, Option[Platform]]

  def findByIds(ids: List[PlatformId]): EitherT[F, RepositoryError, List[Platform]]

  def create(platform: Platform): EitherT[F, RepositoryError, Int]

  def update(platform: Platform): EitherT[F, RepositoryError, Int]

  def delete(id: PlatformId): EitherT[F, RepositoryError, Int]
