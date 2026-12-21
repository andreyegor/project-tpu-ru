package ru.tpu.project.core.service.partner

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class PartnerListResponse(
  partners: List[PartnerResponse],
  total: Long,
  offset: Int,
  limit: Int
)

object PartnerListResponse:
  given Encoder[PartnerListResponse] = deriveEncoder
  given Decoder[PartnerListResponse] = deriveDecoder
  given Schema[PartnerListResponse] = Schema.derived[PartnerListResponse]
