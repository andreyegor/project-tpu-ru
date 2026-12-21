package ru.tpu.project.core.domain.uniapi

import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.user.UserId

case class ApiUserData(
  userId: UserId,
  email: Email,
  profilePicture: Option[LimitedString[0, 2047]],
  firstName: LimitedString[1, 128],
  lastName: LimitedString[1, 128],
  patronym: Option[LimitedString[1, 128]]
)
