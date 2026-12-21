package ru.tpu.project.core.service.user

case class FindUserCardResponse(
  users: List[UserCard],
  total: Int,
  offset: Int,
  limit: Int
)
