package ru.tpu.project.core.service.partner

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.partner.ProjectPartner
import ru.tpu.project.core.domain.partner.ProjectPartnerId

case class PartnerResponse(
  id: ProjectPartnerId,
  name: SafeString[0, 127],
  profilePicture: Option[Link]
)
object PartnerResponse:
  given Encoder[PartnerResponse] = deriveEncoder
  given Decoder[PartnerResponse] = deriveDecoder

  given Schema[PartnerResponse] = Schema.derived

  def fromPartner(p: ProjectPartner): PartnerResponse =
    PartnerResponse(
      id = p.projectPartnerId,
      name = p.name,
      profilePicture = p.profilePicture
    )
