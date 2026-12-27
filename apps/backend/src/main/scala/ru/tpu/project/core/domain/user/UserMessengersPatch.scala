package ru.tpu.project.core.domain.user

import io.circe.Decoder
import io.circe.Encoder
import io.circe.HCursor
import io.circe.generic.semiauto.deriveEncoder

import ru.tpu.project.core.domain.common.strings.LimitedString

case class UserMessengersPatch(
  telegram: Option[Option[LimitedString[1, 255]]] = None,
  vk: Option[Option[LimitedString[1, 255]]] = None,
  element: Option[LimitedString[1, 255]] = None
)

object UserMessengersPatch:
  given Decoder[UserMessengersPatch] = Decoder.instance: c =>
    for
      telegram <- decodePatchField[LimitedString[1, 255]](c, "telegram")
      vk <- decodePatchField[LimitedString[1, 255]](c, "vk")
      element <- c.get[Option[LimitedString[1, 255]]]("element")
    yield UserMessengersPatch(telegram, vk, element)

  private val encoder = deriveEncoder[UserMessengersPatch]
  given Encoder[UserMessengersPatch] = Encoder.instance: patch =>
    val fields = encoder.encodeObject(patch)
    val withTelegram = if patch.telegram.isEmpty then fields.remove("telegram") else fields
    io.circe.Json.fromJsonObject(if patch.vk.isEmpty then withTelegram.remove("vk") else withTelegram)

// None leaves the column unchanged, Some(None) clears it.
private[core] def decodePatchField[A: Decoder](c: HCursor, name: String): Decoder.Result[Option[Option[A]]] =
  if c.downField(name).succeeded then c.get[Option[A]](name).map(Some(_))
  else Right(None)
