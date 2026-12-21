package ru.tpu.project.core.domain.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString

case class UserMessengers(
  telegram: Option[LimitedString[1, 255]],
  vk: Option[LimitedString[1, 255]],
  element: Option[LimitedString[1, 255]]
)

object UserMessengers:
  given Encoder[UserMessengers] = deriveEncoder
  given Decoder[UserMessengers] = deriveDecoder
  val empty: UserMessengers = UserMessengers(None, None, None)

  def elementFromEmail(email: Email): Option[LimitedString[1, 255]] =
    val local = email.value.takeWhile(_ != '@')
    if local.isEmpty then None
    else LimitedString.from[1, 255](s"@$local").toOption
