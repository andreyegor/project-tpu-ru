package ru.tpu.project.core.algebra.repository.checkpoint

import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints

case class FindAllCheckpointsResult(
  checkpoints: List[ProjectCheckpoints],
  total: Long,
  offset: Int,
  limit: Int
)
