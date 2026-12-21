package ru.tpu.project.core.domain.project.role

import doobie.Meta
import io.circe.Decoder
import io.circe.Encoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.id.NanoId

opaque type ProjectRoleId = NanoId[16]

object ProjectRoleId:

  def random: ProjectRoleId = NanoId.random[16]

  def unsafe(s: String): ProjectRoleId = NanoId.unsafe[16](s)

  extension (id: ProjectRoleId) def value: String = id.asInstanceOf[String]

  given Meta[ProjectRoleId] =
    Meta[String].imap(unsafe)(_.asInstanceOf[String])

  given Encoder[ProjectRoleId] = Encoder.encodeString.contramap(_.asInstanceOf[String])

  given Decoder[ProjectRoleId] = Decoder.decodeString.map(unsafe)

  given Schema[ProjectRoleId] = Schema.string
