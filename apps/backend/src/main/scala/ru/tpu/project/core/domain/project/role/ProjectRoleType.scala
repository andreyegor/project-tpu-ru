package ru.tpu.project.core.domain.project.role

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.strings.SafeString

case class ProjectRoleType(
  id: ProjectRoleTypeId,
  name: SafeString[2, 64]
)

object ProjectRoleType:
  given Encoder[ProjectRoleType] = deriveEncoder
  given Decoder[ProjectRoleType] = deriveDecoder
  given Schema[ProjectRoleType] = Schema.derived
