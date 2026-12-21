package ru.tpu.project.core.service.settings

import sttp.tapir.Schema

import ru.tpu.project.core.domain.settings.ModerationMode

case class UpdateModerationModeRequest(mode: ModerationMode)

object UpdateModerationModeRequest:
  given Schema[UpdateModerationModeRequest] = Schema.derived[UpdateModerationModeRequest]
