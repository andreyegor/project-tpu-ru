package ru.tpu.project.core.domain.project.role.application

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import java.time.Instant

import ru.tpu.project.core.domain.common.time.given
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.user.UserId

case class ProjectRoleApplication(
  applicationID: ProjectRoleApplicationId,
  studentID: UserId,
  roleID: ProjectRoleId,
  projectID: ProjectId,
  createdAt: Instant,
  status: ProjectRoleApplicationStatus,
  applicationType: ProjectRoleApplicationType,
)

object ProjectRoleApplication:
  given Encoder[ProjectRoleApplication] = deriveEncoder
  given Decoder[ProjectRoleApplication] = deriveDecoder
  given Schema[ProjectRoleApplication] = Schema.derived
