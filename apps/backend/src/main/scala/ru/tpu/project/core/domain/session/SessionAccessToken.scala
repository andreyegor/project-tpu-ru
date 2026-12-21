package ru.tpu.project.core.domain.session

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat.TextPlain
import sttp.tapir.DecodeResult

opaque type SessionAccessToken = String
object SessionAccessToken:
  def apply(t: String): SessionAccessToken = t
  extension (a: SessionAccessToken) def value: String = a

  given Decoder[SessionAccessToken] =
    Decoder.decodeString.map(SessionAccessToken(_))
  given Encoder[SessionAccessToken] =
    Encoder.encodeString.contramap(_.value.toString)

  given Codec[String, SessionAccessToken, TextPlain] =
    Codec.string.mapDecode(token => DecodeResult.Value(SessionAccessToken(token)))(_.value)
