package ru.tpu.project.core.domain.session

import doobie.postgres.implicits.*
import doobie.util.Get
import doobie.util.Put

import java.util.UUID

opaque type SessionId = UUID

object SessionId:
  def apply(u: UUID): SessionId = u
  def random: SessionId = UUID.randomUUID()
  extension (u: SessionId) def value: UUID = u

  given Get[SessionId] =
    Get[UUID].map(SessionId(_))
  given Put[SessionId] =
    Put[UUID].contramap(_.value)
