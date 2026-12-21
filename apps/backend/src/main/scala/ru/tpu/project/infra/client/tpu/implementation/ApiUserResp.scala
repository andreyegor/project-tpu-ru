package ru.tpu.project.infra.client.tpu.implementation

import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.uniapi.ApiUserData
import ru.tpu.project.core.domain.user.UserId

private[tpu] case class ApiUserResp(
  data: ApiUserRespWrapped
):
  def toApiUserData(profilePic: Option[LimitedString[0, 2047]]): ApiUserData =
    ApiUserData(data.user_id, data.email, profilePic, data.lichnost.imya, data.lichnost.familiya, data.lichnost.otchestvo)

private[tpu] case class ApiUserRespWrapped(
  user_id: UserId,
  email: Email,
  lichnost: Lichnost
)

private[tpu] case class Lichnost(
  familiya: LimitedString[1, 128],
  imya: LimitedString[1, 128],
  otchestvo: Option[LimitedString[1, 128]]
)
