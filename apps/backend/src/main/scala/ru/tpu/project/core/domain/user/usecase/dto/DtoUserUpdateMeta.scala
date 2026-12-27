package ru.tpu.project.core.domain.user.usecase.dto

import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.user.UserMessengersPatch

case class DtoUserUpdateMeta(
  firstName: Option[LimitedString[1, 128]] = None,
  lastName: Option[LimitedString[1, 128]] = None,
  patronym: Option[LimitedString[1, 128]] = None,
  bio: Option[SafeString[0, 512]] = None,
  skillIds: Option[List[UserRoleTypeSkillIds]] = None,
  messengers: Option[UserMessengersPatch] = None,
  portfolioLink: Option[Option[Link]] = None,
  interests: Option[SafeString[100, 500]] = None
)
