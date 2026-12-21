package ru.tpu.project.core.domain.project.sprint

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import java.time.Instant

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId

case class ProjectOverride(
  projectId: ProjectId,
  allowedUntil: Instant,
  adminId: UserId,
  createdAt: Instant
)

object ProjectOverride:
  given Encoder[ProjectOverride] = deriveEncoder[ProjectOverride]
  given Decoder[ProjectOverride] = deriveDecoder[ProjectOverride]
  given Schema[ProjectOverride] = Schema.derived[ProjectOverride]
