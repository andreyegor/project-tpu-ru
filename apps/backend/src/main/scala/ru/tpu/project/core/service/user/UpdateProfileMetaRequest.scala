package ru.tpu.project.core.service.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveEncoder

import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.user.UserMessengersPatch
import ru.tpu.project.core.domain.user.decodePatchField
import ru.tpu.project.core.domain.user.usecase.dto.UserRoleTypeSkillIds

case class UpdateProfileMetaRequest(
  bio: Option[SafeString[0, 512]] = None,
  skills: Option[List[UserRoleTypeSkillIds]] = None,
  messengers: Option[UserMessengersPatch] = None,
  portfolioLink: Option[Option[Link]] = None,
  interests: Option[SafeString[100, 500]] = None
)
object UpdateProfileMetaRequest:
  private val encoder = deriveEncoder[UpdateProfileMetaRequest]
  given Encoder[UpdateProfileMetaRequest] = Encoder.instance: req =>
    val json = encoder(req)
    if req.portfolioLink.isEmpty then json.mapObject(_.remove("portfolioLink")) else json

  given Decoder[UpdateProfileMetaRequest] = Decoder.instance: c =>
    for
      bio <- c.get[Option[SafeString[0, 512]]]("bio")
      skills <- c.get[Option[List[UserRoleTypeSkillIds]]]("skills")
      messengers <- c.get[Option[UserMessengersPatch]]("messengers")
      portfolioLink <- decodePatchField[Link](c, "portfolioLink")
      interests <- c.get[Option[SafeString[100, 500]]]("interests")
    yield UpdateProfileMetaRequest(bio, skills, messengers, portfolioLink, interests)
