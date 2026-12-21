package ru.tpu.project.infra.client.tpu.implementation

import ru.tpu.project.core.domain.common.strings.LimitedString

private[tpu] case class ApiProfilePic(
  exists: Boolean,
  url: Option[LimitedString[0, 2047]]
)
