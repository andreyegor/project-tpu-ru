package ru.tpu.project.core.domain.common.time

import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val fmt = DateTimeFormatter.ISO_LOCAL_DATE

given Encoder[LocalDate] = Encoder.encodeString.contramap(_.format(fmt))

given Decoder[LocalDate] = Decoder.decodeString.emap { s =>
  scala.util.Try(LocalDate.parse(s, fmt)).toEither.left.map(_.getMessage)
}
given Schema[LocalDate] = Schema.string.format("date")
  .map((s: String) => scala.util.Try(LocalDate.parse(s, fmt)).toOption)(_.format(fmt))

given Encoder[Instant] = Encoder.encodeString.contramap(_.toString)
given Decoder[Instant] = Decoder.decodeString.emap(s =>
  scala.util.Try(Instant.parse(s)).toEither.left.map(_.getMessage)
)
given Schema[Instant] = Schema.string.format("date-time")
