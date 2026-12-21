package ru.tpu.project.core.service.partner

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.partner.PartnerRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.ProjectPartner
import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities
import ru.tpu.project.core.service.partner.PartnerResponse.fromPartner

trait PartnerService[F[_]]:
  def getPartner(id: ProjectPartnerId): EitherT[F, AppError, PartnerResponse]
  def createPartner(adminId: UserId, req: CreatePartnerRequest): EitherT[F, AppError, CreatePartnerResponse]
  def findPartners(query: String, offset: Int, limit: Int): EitherT[F, AppError, PartnerListResponse]

object PartnerService:
  def impl[F[_]: Sync](
    partnerRepo: PartnerRepository[F],
    checkCapabilities: CheckCapabilities[F]
  ): PartnerService[F] = new PartnerService[F]:

    override def getPartner(id: ProjectPartnerId): EitherT[F, AppError, PartnerResponse] =
      for {
        partnerOpt <- partnerRepo.find(id).leftWiden[AppError]
        partner <- EitherT.fromOption[F](
          partnerOpt,
          RepositoryError.NotFound("PARTNER_NOT_FOUND", "Partner not found"): AppError
        )
      } yield fromPartner(partner)

    override def createPartner(adminId: UserId, req: CreatePartnerRequest): EitherT[F, AppError, CreatePartnerResponse] =
      for {
        _ <- checkCapabilities.subsetOrError(adminId, Set(UserCapability.CanManagePartners))

        partner = ProjectPartner(
          projectPartnerId = ProjectPartnerId.random,
          name = req.name,
          profilePicture = req.profilePicture
        )

        saved <- partnerRepo.create(partner).leftWiden[AppError]
      } yield CreatePartnerResponse(saved.projectPartnerId)

    override def findPartners(query: String, offset: Int, limit: Int): EitherT[F, AppError, PartnerListResponse] =
      for {
        result <- partnerRepo.findAll(query, offset, limit).leftWiden[AppError]
      } yield
        PartnerListResponse(
          partners = result.partners.map(fromPartner),
          total = result.total,
          offset = result.offset,
          limit = result.limit
        )
