package ru.tpu.project.core.domain.user.roles.student

import doobie.postgres.implicits.*
import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

enum School(val name: String):
  case ISPR extends School("ИШПР")
  case ISHE extends School("ИШЭ")
  case IYATS extends School("ИЯТШ")
  case ISHNKB extends School("ИШНКБ")
  case ISHITR extends School("ИШИТР")
  case ISHNPT extends School("ИШНПТ")
  case BS extends School("БШ")
  case ISHFVP extends School("ИШФВП")
  case ISHKBMT extends School("ИШХБМТ")
  case PISH extends School("ПИШ")
  case SHON extends School("ШОН")

object School:
  private def fromStringUnsafe(name: String): School =
    byName.get(name) match
      case Some(status) => status
      case None => throw new IllegalArgumentException("Invalid role")

  private val byName: Map[String, School] =
    School.values.map(p => p.name -> p).toMap

  given Meta[School] =
    Meta[String].timap(School.fromStringUnsafe)(_.name)
  given Meta[Array[School]] =
    Meta[Array[String]].timap(_.map(School.fromStringUnsafe))(_.map(_.name))

  given Encoder[School] = Encoder.encodeString.contramap(_.name)

  given Decoder[School] = Decoder.decodeString.emap { str =>
    byName.get(str) match
      case Some(value) => Right(value)
      case None => Left(s"Invalid role: $str")
  }

  given Schema[School] = Schema.string
