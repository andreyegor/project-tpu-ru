package ru.tpu.project.core.algebra.repository.user

import ru.tpu.project.core.domain.user.*

case class FindUserPayload(
  users: List[User],
  total: Int,
  offset: Int,
  limit: Int
)
