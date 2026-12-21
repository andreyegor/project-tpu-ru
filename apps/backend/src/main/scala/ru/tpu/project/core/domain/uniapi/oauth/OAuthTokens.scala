package ru.tpu.project.core.domain.uniapi.oauth

import io.circe.Decoder
import io.circe.Encoder

opaque type OAuthRefreshToken = String
object OAuthRefreshToken:
  def apply(t: String): OAuthRefreshToken = t
  extension (r: OAuthRefreshToken)
    def value: String = r

  given Decoder[OAuthRefreshToken] =
    Decoder.decodeString.map(OAuthRefreshToken(_))
  given Encoder[OAuthRefreshToken] =
    Encoder.encodeString.contramap(_.value)

opaque type OAuthAccessToken = String
object OAuthAccessToken:
  def apply(t: String): OAuthAccessToken = t
  extension (a: OAuthAccessToken)
    def value: String = a

  given Decoder[OAuthAccessToken] =
    Decoder.decodeString.map(OAuthAccessToken(_))
  given Encoder[OAuthAccessToken] =
    Encoder.encodeString.contramap(_.value)
