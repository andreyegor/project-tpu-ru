package ru.tpu.project.core.domain.partner

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.user.UserId

enum CustomerRef:
  case Organization(id: ProjectPartnerId)
  case Internal(id: UserId)

object CustomerRef:
  def fromIds(partnerId: Option[ProjectPartnerId], userPartnerId: Option[UserId]): Either[AppError, CustomerRef] =
    (partnerId, userPartnerId) match
      case (Some(id), None) => Right(Organization(id))
      case (None, Some(id)) => Right(Internal(id))
      case _ => Left(ValidationError.Invalid("INVALID_CUSTOMER", "Укажите ровно одного заказчика проекта"))

case class ProjectCustomer(
  projectPartnerId: Option[ProjectPartnerId],
  userPartnerId: Option[UserId],
  name: String,
  profilePicture: Option[Link]
)

object ProjectCustomer:
  given Encoder[ProjectCustomer] = deriveEncoder
  given Decoder[ProjectCustomer] = deriveDecoder
  given Schema[ProjectCustomer] = Schema.derived[ProjectCustomer].description("Заполнен ровно один ID: projectPartnerId организации или userPartnerId пользователя")
