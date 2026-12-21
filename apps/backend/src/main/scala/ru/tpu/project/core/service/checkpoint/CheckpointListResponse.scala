package ru.tpu.project.core.service.checkpoint

import io.circe.Encoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints

case class CheckpointListResponse(
  checkpoints: List[ProjectCheckpoints],
  total: Long,
  offset: Int,
  limit: Int
)

object CheckpointListResponse:
  given Encoder[CheckpointListResponse] = deriveEncoder
  given Schema[CheckpointListResponse] = Schema.derived[CheckpointListResponse]
