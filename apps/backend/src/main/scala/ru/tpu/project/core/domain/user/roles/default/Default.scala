package ru.tpu.project.core.domain.user.roles.default

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.*

case class Default(
  userId: UserId
) extends Role:
  override val typeMeta = Default

object Default extends RoleObject:
  val capabilities: Set[UserCapability] = Set(
    UserCapability.CanUpdateEmailByApi,
    UserCapability.CanUpdateFullNameByApi,
    UserCapability.CanUpdateProfileDescription
  )
  override val managedAutomatically = true
  override val name = "Default"
  given Encoder[Default] = deriveEncoder
  given Decoder[Default] = deriveDecoder
