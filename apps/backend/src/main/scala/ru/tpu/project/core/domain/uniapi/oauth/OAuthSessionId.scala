package ru.tpu.project.core.domain.uniapi.oauth

import doobie.postgres.implicits.*
import doobie.util.Get
import doobie.util.Put

import java.util.UUID

opaque type OAuthSessionId = UUID
object OAuthSessionId:
  def apply(id: UUID): OAuthSessionId = id
  def random: OAuthSessionId = java.util.UUID.randomUUID()
  extension (id: OAuthSessionId)
    def value: UUID = id

  given Get[OAuthSessionId] =
    Get[UUID].map(OAuthSessionId(_))
  given Put[OAuthSessionId] =
    Put[UUID].contramap(_.value)
