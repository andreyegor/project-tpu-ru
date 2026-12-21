package ru.tpu.project.core.service.score

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.user.UserId

case class StudentScoreResponse(
  userId: UserId,
  totalScore: Int
)

object StudentScoreResponse:
  given Encoder[StudentScoreResponse] = deriveEncoder[StudentScoreResponse]
  given Decoder[StudentScoreResponse] = deriveDecoder[StudentScoreResponse]
  given Schema[StudentScoreResponse] = Schema.derived[StudentScoreResponse]
