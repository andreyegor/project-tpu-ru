package ru.tpu.project.core.domain.common.id

import com.aventrix.jnanoid.jnanoid.NanoIdUtils
import doobie.Meta
import io.circe.Decoder
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

opaque type NanoId[Len <: Int] = String

object NanoId:
  private val alphabet = NanoIdUtils.DEFAULT_ALPHABET
  private val alphabetSet = alphabet.toSet

  def unsafe[Len <: Int](s: String)(using v: ValueOf[Len]): NanoId[Len] =
    require(isValid(s), s"Invalid NanoId: $s")
    s

  def fromString[Len <: Int](s: String)(using v: ValueOf[Len]): Option[NanoId[Len]] =
    Option.when(isValid(s))(s)

  def random[Len <: Int](using v: ValueOf[Len]): NanoId[Len] =
    NanoIdUtils.randomNanoId(
      NanoIdUtils.DEFAULT_NUMBER_GENERATOR,
      alphabet,
      v.value
    )

  private def isValid[Len <: Int](s: String)(using v: ValueOf[Len]): Boolean =
    s.length == v.value && s.forall(alphabetSet.contains)

  extension [Len <: Int](id: NanoId[Len]) def value: String = id

  given [L <: Int]: Schema[NanoId[L]] = Schema.string

  given [L <: Int](using ValueOf[L]): Decoder[NanoId[L]] =
    Decoder.decodeString.emap { str =>
      fromString[L](str).toRight(s"Invalid NanoId format or length: $str")
    }

  given [L <: Int](using ValueOf[L]): Codec[String, NanoId[L], CodecFormat.TextPlain] =
    Codec.string.mapDecode { str =>
      fromString[L](str) match
        case Some(id) => DecodeResult.Value(id)
        case None => DecodeResult.Error(str, new IllegalArgumentException(s"Invalid NanoId in URL: $str"))
    }(id => id)

  given [L <: Int]: Meta[NanoId[L]] =
    Meta[String].imap(_.asInstanceOf[NanoId[L]])(_.asInstanceOf[String])
