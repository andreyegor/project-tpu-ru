package ru.tpu.project.core.domain.uniapi.oauth

import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder

opaque type OauthRefreshToken = String
object OauthRefreshToken:
  def apply(t: String): OauthRefreshToken = t
  extension (r: OauthRefreshToken) def value: String = r

  given Meta[OauthRefreshToken] =
    Meta[String].timap(OauthRefreshToken(_))(_.value)
  given Decoder[OauthRefreshToken] =
    Decoder.decodeString.map(OauthRefreshToken(_))
  given Encoder[OauthRefreshToken] =
    Encoder.encodeString.contramap(_.value.toString)
