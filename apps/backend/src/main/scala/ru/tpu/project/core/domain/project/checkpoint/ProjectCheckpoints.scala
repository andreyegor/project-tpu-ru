package ru.tpu.project.core.domain.project.checkpoint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

case class ProjectCheckpoints(
  id: ProjectCheckpointId,
  checkpoints: List[ProjectCheckpoint]
)

object ProjectCheckpoints:
  given Encoder[ProjectCheckpoints] = deriveEncoder
  given Decoder[ProjectCheckpoints] = deriveDecoder

  given Schema[ProjectCheckpoints] = Schema.derived[ProjectCheckpoints]
