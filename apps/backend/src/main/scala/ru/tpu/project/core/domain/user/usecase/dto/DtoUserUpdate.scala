package ru.tpu.project.core.domain.user.usecase.dto
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.user.*
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdateMeta

case class DtoUserUpdate(
  userID: UserId,
  email: Option[Email] = None,
  profilePicture: Option[Option[LimitedString[0, 2047]]] = None,
  meta: Option[DtoUserUpdateMeta] = None
)

object DtoUserUpdate:
  def fromApiUserData(apiUserData: ApiUserData): DtoUserUpdate =
    DtoUserUpdate(
      apiUserData.userId,
      Some(apiUserData.email),
      Some(apiUserData.profilePicture),
      Some(
        DtoUserUpdateMeta(
          firstName = Some(apiUserData.firstName),
          lastName = Some(apiUserData.lastName),
          patronym = apiUserData.patronym,
          messengers = Some(
            DtoUserUpdateMessengers(
              element = UserMessengers.elementFromEmail(apiUserData.email).map(Some(_))
            )
          )
        )
      )
    )
