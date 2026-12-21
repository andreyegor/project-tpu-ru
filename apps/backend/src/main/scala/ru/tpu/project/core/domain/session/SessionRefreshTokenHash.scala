package ru.tpu.project.core.domain.session

import doobie.util.Get
import doobie.util.Put

import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.session.SessionRefreshToken

opaque type SessionRefreshTokenHash = String
object SessionRefreshTokenHash:
  def apply(r: SessionRefreshToken)(using hs: Hasher): SessionRefreshTokenHash =
    hs.hash(r.value)
  private def fromString(s: String): SessionRefreshTokenHash = s
  extension (h: SessionRefreshTokenHash)
    def value: String = h
    def verify(r: SessionRefreshToken)(using hs: Hasher): Boolean =
      hs.verify(h.value, r.value)

  given Get[SessionRefreshTokenHash] =
    Get[String].map(SessionRefreshTokenHash.fromString)
  given Put[SessionRefreshTokenHash] =
    Put[String].contramap(_.value)
