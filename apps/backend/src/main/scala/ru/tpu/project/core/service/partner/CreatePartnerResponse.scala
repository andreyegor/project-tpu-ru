package ru.tpu.project.core.service.partner

import io.circe.Encoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.partner.ProjectPartnerId

case class CreatePartnerResponse(partnerId: ProjectPartnerId)

object CreatePartnerResponse:
  private given Encoder[ProjectPartnerId] = Encoder.encodeString.contramap(_.asInstanceOf[String])

  given Encoder[CreatePartnerResponse] = deriveEncoder
  given Schema[CreatePartnerResponse] = Schema.derived
