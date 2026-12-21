package ru.tpu.project.core.algebra.repository.partner

import ru.tpu.project.core.domain.partner.ProjectPartner

case class FindAllPartnersResult(
  partners: List[ProjectPartner],
  total: Long,
  offset: Int,
  limit: Int
)
