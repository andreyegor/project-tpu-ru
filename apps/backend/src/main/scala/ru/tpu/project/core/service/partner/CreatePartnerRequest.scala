package ru.tpu.project.core.service.partner

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString

case class CreatePartnerRequest(
  name: SafeString[0, 127],
  profilePicture: Option[Link]
)

object CreatePartnerRequest:
  given Encoder[CreatePartnerRequest] = deriveEncoder
  given Decoder[CreatePartnerRequest] = deriveDecoder
  given Schema[CreatePartnerRequest] = Schema.derived
