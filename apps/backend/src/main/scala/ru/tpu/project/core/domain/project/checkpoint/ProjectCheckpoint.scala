package ru.tpu.project.core.domain.project.checkpoint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import java.time.LocalDate

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.common.time.given

case class ProjectCheckpoint(
  title: SafeString[0, 255],
  deadline: LocalDate
)

object ProjectCheckpoint:
  given Encoder[ProjectCheckpoint] = deriveEncoder
  given Decoder[ProjectCheckpoint] = deriveDecoder
  given Schema[ProjectCheckpoint] = Schema.derived
