package ru.tpu.project.core.domain.user.usecase.dto

import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString

case class DtoUserUpdateMessengers(
  telegram: Option[Option[LimitedString[1, 255]]] = None,
  vk: Option[Option[LimitedString[1, 255]]] = None,
  element: Option[Option[LimitedString[1, 255]]] = None
)

case class DtoUserUpdateMeta(
  firstName: Option[LimitedString[1, 128]] = None,
  lastName: Option[LimitedString[1, 128]] = None,
  patronym: Option[LimitedString[1, 128]] = None,
  bio: Option[SafeString[0, 512]] = None,
  skillIds: Option[List[UserRoleTypeSkillIds]] = None,
  messengers: Option[DtoUserUpdateMessengers] = None,
  portfolioLink: Option[Option[Link]] = None,
  interests: Option[SafeString[100, 500]] = None
)
