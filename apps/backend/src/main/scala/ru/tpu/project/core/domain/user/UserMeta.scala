package ru.tpu.project.core.domain.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.common.strings.*

case class UserMeta(
  firstName: LimitedString[1, 255],
  lastName: LimitedString[1, 255],
  patronym: Option[LimitedString[1, 255]] = None,
  bio: SafeString[0, 511],
  skills: List[UserRoleTypeSkills],
  messengers: UserMessengers,
  portfolioLink: Option[Link] = None,
  interests: Option[SafeString[100, 500]] = None
)

object UserMeta:
  given Encoder[UserMeta] = deriveEncoder[UserMeta]
  given Decoder[UserMeta] = deriveDecoder[UserMeta]
