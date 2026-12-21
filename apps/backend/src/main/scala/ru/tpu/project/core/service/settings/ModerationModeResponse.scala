package ru.tpu.project.core.service.settings

import sttp.tapir.Schema

import ru.tpu.project.core.domain.settings.ModerationMode

case class ModerationModeResponse(mode: ModerationMode)

object ModerationModeResponse:
  given Schema[ModerationModeResponse] = Schema.derived[ModerationModeResponse]
