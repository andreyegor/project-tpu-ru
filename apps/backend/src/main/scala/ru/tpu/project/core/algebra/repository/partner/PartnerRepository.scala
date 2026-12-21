package ru.tpu.project.core.algebra.repository.partner

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.*

trait PartnerRepository[F[_]]:
  def find(id: ProjectPartnerId): EitherT[F, RepositoryError, Option[ProjectPartner]]
  def findAll(query: String, offset: Int, limit: Int): EitherT[F, RepositoryError, FindAllPartnersResult]
  def create(p: ProjectPartner): EitherT[F, RepositoryError, ProjectPartner]
