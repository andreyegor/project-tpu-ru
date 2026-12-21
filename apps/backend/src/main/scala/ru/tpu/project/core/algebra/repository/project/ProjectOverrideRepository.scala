package ru.tpu.project.core.algebra.repository.project

import cats.data.EitherT

import java.time.Instant

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.sprint.ProjectOverride

trait ProjectOverrideRepository[F[_]]:
  def saveOverride(overrideObj: ProjectOverride): EitherT[F, RepositoryError, Unit]
  def isOverrideActive(projectId: ProjectId, now: Instant): EitherT[F, RepositoryError, Boolean]
