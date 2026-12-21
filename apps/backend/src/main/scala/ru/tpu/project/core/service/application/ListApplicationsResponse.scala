package ru.tpu.project.core.service.application

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication

case class ListApplicationsResponse(
  applications: List[ProjectRoleApplication],
  total: Long,
  offset: Int,
  limit: Int
)

object ListApplicationsResponse:
  given Encoder[ListApplicationsResponse] = deriveEncoder
  given Decoder[ListApplicationsResponse] = deriveDecoder
  given Schema[ListApplicationsResponse] = Schema.derived
