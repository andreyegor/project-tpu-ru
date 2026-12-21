package ru.tpu.project.core.domain.user.roles.student

import doobie.postgres.implicits.*
import doobie.util.meta.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

enum Course(val name: String):
  case First extends Course("1")
  case Second extends Course("2")
  case Third extends Course("3")
  case Fourth extends Course("4")
  case Fifth extends Course("5")
  case Sixth extends Course("6")
  case FirstMag extends Course("1 магистратура")
  case SecondMag extends Course("2 магистратура")

object Course:
  private def fromStringUnsafe(name: String): Course =
    byName.get(name) match
      case Some(school) => school
      case None => throw new IllegalArgumentException()

  private val byName: Map[String, Course] =
    Course.values.map(p => p.name -> p).toMap

  given Meta[Course] =
    Meta[String].timap(Course.fromStringUnsafe)(_.name)
  given Meta[Array[Course]] =
    Meta[Array[String]].timap(_.map(Course.fromStringUnsafe))(_.map(_.name))

  given Encoder[Course] = Encoder.encodeString.contramap(_.name)

  given Decoder[Course] = Decoder.decodeString.emap { str =>
    byName.get(str) match
      case Some(value) => Right(value)
      case None => Left(s"Invalid status: $str")
  }

  given Schema[Course] = Schema.string
