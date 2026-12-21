package ru.tpu.project.core.domain.project.usecase.dto

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import sttp.tapir.Schema

import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

case class DtoUpdateStudyPrdMeta(
  prerequisites: SafeString[200, 600],
  projectGoal: SafeString[100, 500],
  keyFunctionality: LimitedList[0, 6, SafeString[30, 300]]
)

object DtoUpdateStudyPrdMeta:
  given Decoder[DtoUpdateStudyPrdMeta] = deriveDecoder
  given Encoder[DtoUpdateStudyPrdMeta] = deriveEncoder
  given Schema[DtoUpdateStudyPrdMeta] = Schema.derived

case class DtoUpdateCasePrdMeta(
  prerequisites: SafeString[200, 600],
  audience: LimitedList[1, 3, DtoAudienceSegmentUpdate],
  projectGoal: SafeString[100, 500],
  functional: List[SafeString[50, 600]],
  problemStatement: SafeString[100, 1500]
)

object DtoUpdateCasePrdMeta:
  given Decoder[DtoUpdateCasePrdMeta] = deriveDecoder
  given Encoder[DtoUpdateCasePrdMeta] = deriveEncoder
  given Schema[DtoUpdateCasePrdMeta] = Schema.derived

case class DtoUpdateRealPrdMeta(
  productVision: SafeString[100, 500],
  audience: LimitedList[1, 3, DtoAudienceSegmentUpdate],
  projectGoal: SafeString[100, 500],
  businessGoal: SafeString[100, 500],
  functional: List[SafeString[100, 500]],
  nonFunctional: List[SafeString[100, 500]],
  businessMetrics: List[SafeString[100, 500]],
  projectPlan: List[SafeString[100, 500]]
)

// Теперь НЕ содержит title/description — они вынесены в DtoProjectUpdate напрямую.
// Хранит только тип-специфичный контент (prdMeta).
sealed trait DtoProjectDetailsUpdate

object DtoProjectDetailsUpdate:
  case class Study(prdMeta: DtoUpdateStudyPrdMeta) extends DtoProjectDetailsUpdate
  case class Case(prdMeta: DtoUpdateCasePrdMeta) extends DtoProjectDetailsUpdate
  case class Real(prdMeta: DtoUpdateRealPrdMeta) extends DtoProjectDetailsUpdate

case class DtoAudienceSegmentUpdate(
  title: SafeString[1, 70],
  minAge: Option[Int],
  maxAge: Option[Int],
  description: SafeString[100, 200]
)

object DtoAudienceSegmentUpdate:
  given Encoder[DtoAudienceSegmentUpdate] = deriveEncoder
  given Decoder[DtoAudienceSegmentUpdate] = deriveDecoder
  given Schema[DtoAudienceSegmentUpdate] = Schema.derived

case class RoleUpdateData(
  placesCount: Int,
  minPlacesCount: Int,
  roleTypeId: ProjectRoleTypeId,
)
