package ru.tpu.project.core.service.user

import io.circe.Encoder
import io.circe.generic.semiauto.*
import io.scalaland.chimney.dsl.*

import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMeta
import ru.tpu.project.core.domain.user.roles.UserCapability

case class UserResponse(
  userId: UserId,
  email: Email,
  profilePicture: Option[LimitedString[0, 2047]],
  capabilities: Set[UserCapability],
  roles: Map[String, RoleResponseUpdate],
  meta: UserMeta
)
object UserResponse:
  given Encoder[UserResponse] = deriveEncoder

  def fromUser(user: User): UserResponse =
    user
      .into[UserResponse]
      .withFieldComputed(_.roles, u => u.roles.map(r => r.getClass.getSimpleName -> RoleResponseUpdate.fromRole(r)).toMap)
      .transform
