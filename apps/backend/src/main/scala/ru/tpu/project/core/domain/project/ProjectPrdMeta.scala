package ru.tpu.project.core.domain.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.SafeString

trait ProjectPrdMeta

case class AudienceSegment(
  title: SafeString[1, 70],
  minAge: Option[Int],
  maxAge: Option[Int],
  description: SafeString[100, 200]
)

object AudienceSegment:
  given Encoder[AudienceSegment] = deriveEncoder
  given Decoder[AudienceSegment] = deriveDecoder
  given Schema[AudienceSegment] = Schema.derived

case class StudyPrdMeta(
  prerequisites: SafeString[200, 600],
  projectGoal: SafeString[100, 500],
  keyFunctionality: LimitedList[0, 6, SafeString[30, 300]]
) extends ProjectPrdMeta

object StudyPrdMeta:
  given Encoder[StudyPrdMeta] = deriveEncoder
  given Decoder[StudyPrdMeta] = deriveDecoder
  given Schema[StudyPrdMeta] = Schema.derived

case class CasePrdMeta(
  prerequisites: SafeString[200, 600],
  audience: LimitedList[1, 3, AudienceSegment],
  projectGoal: SafeString[100, 500],
  functional: List[SafeString[50, 600]],
  problemStatement: SafeString[100, 1500]
) extends ProjectPrdMeta

object CasePrdMeta:
  given Encoder[CasePrdMeta] = deriveEncoder
  given Decoder[CasePrdMeta] = deriveDecoder
  given Schema[CasePrdMeta] = Schema.derived

case class RealPrdMeta(
  productVision: SafeString[100, 500],
  audience: LimitedList[1, 3, AudienceSegment],
  projectGoal: SafeString[100, 500],
  businessGoal: SafeString[100, 600],
  functional: List[SafeString[50, 600]],
  nonFunctional: List[SafeString[50, 500]],
  businessMetrics: List[SafeString[50, 200]],
  projectPlan: List[SafeString[100, 400]]
) extends ProjectPrdMeta

object RealPrdMeta:
  given Encoder[RealPrdMeta] = deriveEncoder
  given Decoder[RealPrdMeta] = deriveDecoder
  given Schema[RealPrdMeta] = Schema.derived
