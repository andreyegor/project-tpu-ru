package ru.tpu.project.core.algebra.repository.project

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint

case class ProjectStatusSnapshot(
  id: ProjectId,
  status: ProjectStatus,
  checkpoints: List[ProjectCheckpoint]
)
