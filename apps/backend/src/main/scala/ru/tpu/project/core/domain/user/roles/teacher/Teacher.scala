package ru.tpu.project.core.domain.user.roles.teacher

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject

case class Teacher(
  userId: UserId
) extends Role:
  override val typeMeta = Teacher

object Teacher extends RoleObject:
  override val capabilities = Set()
  override val managedAutomatically = false
  override val name = "Teacher"
  given Encoder[Teacher] = deriveEncoder
  given Decoder[Teacher] = deriveDecoder
