package ru.tpu.project.core.service.project

import io.circe.Decoder
import io.circe.Encoder
import io.circe.derivation.Configuration
import io.circe.generic.semiauto.deriveDecoder
import io.circe.generic.semiauto.deriveEncoder
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.into
import io.scalaland.chimney.dsl.transformInto
import sttp.tapir.FieldName
import sttp.tapir.Schema
import sttp.tapir.Schema.SName
import sttp.tapir.SchemaType

import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.usecase.dto.DtoAudienceSegmentUpdate
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectDetailsUpdate
import ru.tpu.project.core.domain.project.usecase.dto.DtoUpdateCasePrdMeta
import ru.tpu.project.core.domain.project.usecase.dto.DtoUpdateRealPrdMeta
import ru.tpu.project.core.domain.project.usecase.dto.DtoUpdateStudyPrdMeta

import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.user.UserId

// Каждый подтип несёт опциональную prdMeta.
// toDetailsUpdate возвращает None, если ни один обязательный контент не пришёл.
sealed trait UpdateProjectRequest:
  def partnerId: Option[ProjectPartnerId]
  def userPartnerId: Option[UserId]
  def title: Option[SafeString[35, 100]]
  def description: Option[SafeString[100, 500]]
  def roles: Option[List[RoleUpdateDto]]
  def roleIdsToDelete: Option[Set[ProjectRoleId]]
  def primaryTagId: Option[ProjectTagId]
  def tagIds: Option[Set[ProjectTagId]]
  def repository: Option[List[ProjectPlatformLink]]
  def taskTracker: Option[List[ProjectPlatformLink]]
  def otherPlatforms: Option[List[ProjectPlatformLink]]
  def customCheckpoints: Option[List[ProjectCheckpoint]]

  // Возвращает Some, только если хватает данных для обновления prdMeta
  def toDetailsUpdate: Option[DtoProjectDetailsUpdate]

object UpdateProjectRequest:
  given given_Configuration: Configuration = Configuration.default.withDiscriminator("type")

  case class Study(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    title: Option[SafeString[35, 100]] = None,
    description: Option[SafeString[100, 500]] = None,
    roles: Option[List[RoleUpdateDto]] = None,
    roleIdsToDelete: Option[Set[ProjectRoleId]] = None,
    primaryTagId: Option[ProjectTagId] = None,
    tagIds: Option[Set[ProjectTagId]] = None,
    repository: Option[List[ProjectPlatformLink]] = None,
    taskTracker: Option[List[ProjectPlatformLink]] = None,
    otherPlatforms: Option[List[ProjectPlatformLink]] = None,
    customCheckpoints: Option[List[ProjectCheckpoint]] = None,
    prdMeta: Option[UpdateStudyPrdMeta] = None
  ) extends UpdateProjectRequest:

    override def toDetailsUpdate: Option[DtoProjectDetailsUpdate] =
      prdMeta.map(prd => DtoProjectDetailsUpdate.Study(prd.into[DtoUpdateStudyPrdMeta].transform))

  case class Case(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    title: Option[SafeString[35, 100]] = None,
    description: Option[SafeString[100, 500]] = None,
    roles: Option[List[RoleUpdateDto]] = None,
    roleIdsToDelete: Option[Set[ProjectRoleId]] = None,
    primaryTagId: Option[ProjectTagId] = None,
    tagIds: Option[Set[ProjectTagId]] = None,
    repository: Option[List[ProjectPlatformLink]] = None,
    taskTracker: Option[List[ProjectPlatformLink]] = None,
    otherPlatforms: Option[List[ProjectPlatformLink]] = None,
    customCheckpoints: Option[List[ProjectCheckpoint]] = None,
    prdMeta: Option[UpdateCasePrdMeta] = None
  ) extends UpdateProjectRequest:

    override def toDetailsUpdate: Option[DtoProjectDetailsUpdate] =
      prdMeta.map(prd => DtoProjectDetailsUpdate.Case(prd.into[DtoUpdateCasePrdMeta].transform))

  case class Real(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    title: Option[SafeString[35, 100]] = None,
    description: Option[SafeString[100, 500]] = None,
    roles: Option[List[RoleUpdateDto]] = None,
    roleIdsToDelete: Option[Set[ProjectRoleId]] = None,
    primaryTagId: Option[ProjectTagId] = None,
    tagIds: Option[Set[ProjectTagId]] = None,
    repository: Option[List[ProjectPlatformLink]] = None,
    taskTracker: Option[List[ProjectPlatformLink]] = None,
    otherPlatforms: Option[List[ProjectPlatformLink]] = None,
    customCheckpoints: Option[List[ProjectCheckpoint]] = None,
    prdMeta: Option[UpdateRealPrdMeta] = None
  ) extends UpdateProjectRequest:

    override def toDetailsUpdate: Option[DtoProjectDetailsUpdate] =
      prdMeta.map(prd => DtoProjectDetailsUpdate.Real(prd.transformInto[DtoUpdateRealPrdMeta]))

  import io.circe.derivation.{ConfiguredDecoder, ConfiguredEncoder}

  given Decoder[UpdateProjectRequest] = ConfiguredDecoder.derived[UpdateProjectRequest]

  given Encoder[UpdateProjectRequest] = ConfiguredEncoder.derived[UpdateProjectRequest]

  given Schema[UpdateProjectRequest] =
    val base = Schema.derived[UpdateProjectRequest]
    base.schemaType match
      case s: SchemaType.SCoproduct[UpdateProjectRequest @unchecked] =>
        val pkg = "ru.tpu.project.core.service.project.UpdateProjectRequest"
        base.copy(schemaType = s.addDiscriminatorField(
          FieldName("type"),
          Schema.string,
          Map(
            "Study" -> SchemaType.SRef[Any](SName(s"$pkg.Study")),
            "Case" -> SchemaType.SRef[Any](SName(s"$pkg.Case")),
            "Real" -> SchemaType.SRef[Any](SName(s"$pkg.Real"))
          )
        ))
      case _ => base

case class AudienceSegmentUpdate(
  title: SafeString[1, 70],
  minAge: Option[Int],
  maxAge: Option[Int],
  description: SafeString[100, 200]
)

object AudienceSegmentUpdate:
  given Decoder[AudienceSegmentUpdate] = deriveDecoder
  given Encoder[AudienceSegmentUpdate] = deriveEncoder
  given Schema[AudienceSegmentUpdate] = Schema.derived

  given audienceLimitedListTransformer: Transformer[
    LimitedList[1, 3, AudienceSegmentUpdate],
    LimitedList[1, 3, DtoAudienceSegmentUpdate]
  ] with
    def transform(
      src: LimitedList[1, 3, AudienceSegmentUpdate]
    ): LimitedList[1, 3, DtoAudienceSegmentUpdate] =
      LimitedList.trust(src.value.map(_.transformInto[DtoAudienceSegmentUpdate]))

case class RoleUpdateDto(
  roleId: Option[ProjectRoleId],
  roleTypeId: ProjectRoleTypeId,
  placesCount: Int,
  minPlacesCount: Int,
)

object RoleUpdateDto:
  given Decoder[RoleUpdateDto] = deriveDecoder[RoleUpdateDto]
  given Encoder[RoleUpdateDto] = deriveEncoder[RoleUpdateDto]
  given Schema[RoleUpdateDto] = Schema.derived[RoleUpdateDto]

case class UpdateStudyPrdMeta(
  prerequisites: SafeString[200, 600],
  projectGoal: SafeString[100, 500],
  keyFunctionality: LimitedList[0, 6, SafeString[30, 300]]
)

object UpdateStudyPrdMeta:
  given Decoder[UpdateStudyPrdMeta] = deriveDecoder
  given Encoder[UpdateStudyPrdMeta] = deriveEncoder
  given Schema[UpdateStudyPrdMeta] = Schema.derived

case class UpdateCasePrdMeta(
  prerequisites: SafeString[200, 600],
  audience: LimitedList[1, 3, AudienceSegmentUpdate],
  projectGoal: SafeString[100, 500],
  functional: List[SafeString[50, 600]],
  problemStatement: SafeString[100, 1500]
)

object UpdateCasePrdMeta:
  given Decoder[UpdateCasePrdMeta] = deriveDecoder
  given Encoder[UpdateCasePrdMeta] = deriveEncoder
  given Schema[UpdateCasePrdMeta] = Schema.derived

case class UpdateRealPrdMeta(
  productVision: SafeString[100, 500],
  audience: LimitedList[1, 3, DtoAudienceSegmentUpdate],
  projectGoal: SafeString[100, 500],
  businessGoal: SafeString[100, 500],
  functional: List[SafeString[100, 500]],
  nonFunctional: List[SafeString[100, 500]],
  businessMetrics: List[SafeString[100, 500]],
  projectPlan: List[SafeString[100, 500]]
)

object UpdateRealPrdMeta:
  given Decoder[UpdateRealPrdMeta] = deriveDecoder
  given Encoder[UpdateRealPrdMeta] = deriveEncoder
  given Schema[UpdateRealPrdMeta] = Schema.derived
