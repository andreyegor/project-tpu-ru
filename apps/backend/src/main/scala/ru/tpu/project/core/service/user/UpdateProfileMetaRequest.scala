package ru.tpu.project.core.service.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.HCursor
import io.circe.Json
import io.circe.syntax.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.user.usecase.dto.UserRoleTypeSkillIds

case class UpdateUserMessengers(
  telegram: Option[Option[LimitedString[1, 255]]] = None,
  vk: Option[Option[LimitedString[1, 255]]] = None,
  element: Option[Option[LimitedString[1, 255]]] = None
)

object UpdateUserMessengers:
  private[user] def decodePatchField[A: Decoder](c: HCursor, field: String): Decoder.Result[Option[Option[A]]] =
    val down = c.downField(field)
    if !down.succeeded then Right(None)
    else if down.focus.exists(_.isNull) then Right(Some(None))
    else down.as[A].map(value => Some(Some(value)))

  private[user] def encodePatchField[A: Encoder](field: String, value: Option[Option[A]]): Option[(String, Json)] =
    value.map:
      case None => field -> Json.Null
      case Some(v) => field -> v.asJson

  given Encoder[UpdateUserMessengers] = Encoder.instance { m =>
    val fields = List(
      encodePatchField("telegram", m.telegram),
      encodePatchField("vk", m.vk),
      encodePatchField("element", m.element)
    ).flatten
    Json.obj(fields*)
  }

  given Decoder[UpdateUserMessengers] = Decoder.instance { c =>
    for
      telegram <- decodePatchField[LimitedString[1, 255]](c, "telegram")
      vk <- decodePatchField[LimitedString[1, 255]](c, "vk")
      element <- decodePatchField[LimitedString[1, 255]](c, "element")
    yield UpdateUserMessengers(telegram = telegram, vk = vk, element = element)
  }

  given Schema[UpdateUserMessengers] = Schema.derived

case class UpdateProfileMetaRequest(
  bio: Option[SafeString[0, 512]] = None,
  skills: Option[List[UserRoleTypeSkillIds]] = None,
  messengers: Option[UpdateUserMessengers] = None,
  portfolioLink: Option[Option[Link]] = None,
  interests: Option[SafeString[100, 500]] = None
)

object UpdateProfileMetaRequest:
  given Encoder[UpdateProfileMetaRequest] = Encoder.instance { r =>
    val fields = List(
      r.bio.map(v => "bio" -> v.asJson),
      r.skills.map(v => "skills" -> v.asJson),
      r.messengers.map(v => "messengers" -> v.asJson),
      UpdateUserMessengers.encodePatchField("portfolioLink", r.portfolioLink),
      r.interests.map(v => "interests" -> v.asJson)
    ).flatten
    Json.obj(fields*)
  }

  given Decoder[UpdateProfileMetaRequest] = Decoder.instance { c =>
    for
      bio <- c.get[Option[SafeString[0, 512]]]("bio")
      skills <- c.get[Option[List[UserRoleTypeSkillIds]]]("skills")
      messengers <- c.get[Option[UpdateUserMessengers]]("messengers")
      portfolioLink <- UpdateUserMessengers.decodePatchField[Link](c, "portfolioLink")
      interests <- c.get[Option[SafeString[100, 500]]]("interests")
    yield
      UpdateProfileMetaRequest(
        bio = bio,
        skills = skills,
        messengers = messengers,
        portfolioLink = portfolioLink,
        interests = interests
      )
  }

  given Schema[UpdateProfileMetaRequest] = Schema.derived
