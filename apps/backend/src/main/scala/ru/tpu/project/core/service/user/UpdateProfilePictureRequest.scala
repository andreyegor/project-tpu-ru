package ru.tpu.project.core.service.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder

import ru.tpu.project.core.domain.common.strings.Link

case class UpdateProfilePictureRequest(
  profilePicture: Option[Link]
)
object UpdateProfilePictureRequest:
  given Encoder[UpdateProfilePictureRequest] = deriveEncoder
  given Decoder[UpdateProfilePictureRequest] = deriveDecoder
