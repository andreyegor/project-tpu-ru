package ru.tpu.project.core.algebra.repository.application

import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication

case class FindUserApplicationsResult(
  applications: List[ProjectRoleApplication],
  total: Long,
  offset: Int,
  limit: Int
)
