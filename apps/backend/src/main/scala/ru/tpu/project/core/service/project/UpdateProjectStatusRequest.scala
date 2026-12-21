package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class UpdateProjectStatusRequest(
  comment: Option[String]
)

object UpdateProjectStatusRequest:
  given Decoder[UpdateProjectStatusRequest] = deriveDecoder

  given Encoder[UpdateProjectStatusRequest] = deriveEncoder

  given Schema[UpdateProjectStatusRequest] = Schema.derived
