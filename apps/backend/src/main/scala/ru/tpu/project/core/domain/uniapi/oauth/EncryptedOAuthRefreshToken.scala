package ru.tpu.project.core.domain.uniapi.oauth

import doobie.util.Get
import doobie.util.Put

opaque type EncryptedOAuthRefreshToken = String
object EncryptedOAuthRefreshToken:
  def apply(t: String): EncryptedOAuthRefreshToken = t
  extension (t: EncryptedOAuthRefreshToken)
    def value: String = t

  given Get[EncryptedOAuthRefreshToken] =
    Get[String].map(EncryptedOAuthRefreshToken(_))
  given Put[EncryptedOAuthRefreshToken] =
    Put[String].contramap(_.value)
