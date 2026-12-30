package ru.tpu.project.core.service.project

import cats.syntax.all.*
import io.circe.Decoder
import io.circe.Encoder
import io.circe.derivation.Configuration
import io.scalaland.chimney.dsl.*
import sttp.tapir.FieldName
import sttp.tapir.Schema
import sttp.tapir.Schema.SName
import sttp.tapir.SchemaType

import java.time.Instant

import ru.tpu.project.core.domain.partner.CustomerRef

import ru.tpu.project.core.algebra.repository.project.*
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRole
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.user.UserId

import CreateProjectRequest.given_Configuration

sealed trait CreateProjectRequest:
  def partnerId: Option[ProjectPartnerId]
  def userPartnerId: Option[UserId]
  def meta: ProjectMeta
  def roles: Set[CreateProjectRolePayload]
  def checkpoints: ProjectCheckpointId
  def customCheckpoints: List[ProjectCheckpoint]
  def primaryTagId: ProjectTagId
  def tagIds: Set[ProjectTagId]
  def repository: List[ProjectPlatformLink]
  def taskTracker: List[ProjectPlatformLink]
  def otherPlatforms: List[ProjectPlatformLink]

  def toCreateProjectPayload(ownerId: UserId)(using now: Instant): Either[AppError, CreateProjectPayload] =
    val domainRolesEither: Either[AppError, Set[ProjectRole]] = roles.toList.traverse { payload =>
      ProjectRole.create(
        roleId = ProjectRoleId.random,
        roleType = ProjectRoleType(payload.roleTypeId, SafeString.trust("")),
        placesCount = payload.placesCount,
        minPlacesCount = payload.minPlacesCount,
        places = Set.empty,
        skills = payload.skillIds.map(id => Skill(id, SafeString.trust(""), payload.roleTypeId)),
      )
    }.map(_.toSet)

    for
      customer <- CustomerRef.fromIds(partnerId, userPartnerId)
      validRoles <- domainRolesEither
    yield toCreateSpecificProjectPayload(ownerId, customer, validRoles)

  protected def toCreateSpecificProjectPayload(ownerId: UserId, customer: CustomerRef, validRoles: Set[ProjectRole])(using now: Instant): CreateProjectPayload

object CreateProjectRequest:
  given given_Configuration: Configuration = Configuration.default.withDiscriminator("type")

  case class Study(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    meta: ProjectMeta,
    roles: Set[CreateProjectRolePayload],
    checkpoints: ProjectCheckpointId,
    customCheckpoints: List[ProjectCheckpoint],
    prdMeta: StudyPrdMeta,
    primaryTagId: ProjectTagId,
    tagIds: Set[ProjectTagId],
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink]
  ) extends CreateProjectRequest:

    override protected def toCreateSpecificProjectPayload(ownerId: UserId, customer: CustomerRef, validRoles: Set[ProjectRole])(using now: Instant): CreateProjectPayload =
      this.into[CreateStudyProjectPayload]
        .withFieldRenamed(_.tagIds, _.tags)
        .withFieldConst(_.id, ProjectId.random)
        .withFieldConst(_.ownerId, ownerId)
        .withFieldConst(_.customer, customer)
        .withFieldConst(_.status, ProjectStatus.Pending)
        .withFieldConst(_.roles, validRoles)
        .withFieldConst(_.createdAt, now)
        .withFieldConst(_.editedAt, None)
        .withFieldConst(_.approvedAt, None)
        .transform

  case class Case(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    meta: ProjectMeta,
    roles: Set[CreateProjectRolePayload],
    checkpoints: ProjectCheckpointId,
    customCheckpoints: List[ProjectCheckpoint],
    prdMeta: CasePrdMeta,
    primaryTagId: ProjectTagId,
    tagIds: Set[ProjectTagId],
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink]
  ) extends CreateProjectRequest:

    override protected def toCreateSpecificProjectPayload(ownerId: UserId, customer: CustomerRef, validRoles: Set[ProjectRole])(using now: Instant): CreateProjectPayload =
      this.into[CreateCaseProjectPayload]
        .withFieldRenamed(_.tagIds, _.tags)
        .withFieldConst(_.id, ProjectId.random)
        .withFieldConst(_.ownerId, ownerId)
        .withFieldConst(_.customer, customer)
        .withFieldConst(_.status, ProjectStatus.Pending)
        .withFieldConst(_.roles, validRoles)
        .withFieldConst(_.createdAt, now)
        .withFieldConst(_.editedAt, None)
        .withFieldConst(_.approvedAt, None)
        .transform

  case class Real(
    partnerId: Option[ProjectPartnerId] = None,
    userPartnerId: Option[UserId] = None,
    meta: ProjectMeta,
    roles: Set[CreateProjectRolePayload],
    checkpoints: ProjectCheckpointId,
    customCheckpoints: List[ProjectCheckpoint],
    prdMeta: RealPrdMeta,
    primaryTagId: ProjectTagId,
    tagIds: Set[ProjectTagId],
    repository: List[ProjectPlatformLink],
    taskTracker: List[ProjectPlatformLink],
    otherPlatforms: List[ProjectPlatformLink]
  ) extends CreateProjectRequest:

    override protected def toCreateSpecificProjectPayload(ownerId: UserId, customer: CustomerRef, validRoles: Set[ProjectRole])(using now: Instant): CreateProjectPayload =
      this.into[CreateRealProjectPayload]
        .withFieldRenamed(_.tagIds, _.tags)
        .withFieldConst(_.id, ProjectId.random)
        .withFieldConst(_.ownerId, ownerId)
        .withFieldConst(_.customer, customer)
        .withFieldConst(_.status, ProjectStatus.Pending)
        .withFieldConst(_.roles, validRoles)
        .withFieldConst(_.createdAt, now)
        .withFieldConst(_.editedAt, None)
        .withFieldConst(_.approvedAt, None)
        .transform

  import io.circe.derivation.{ConfiguredDecoder, ConfiguredEncoder}

  given Decoder[CreateProjectRequest] = ConfiguredDecoder.derived[CreateProjectRequest]

  given Encoder[CreateProjectRequest] = ConfiguredEncoder.derived[CreateProjectRequest]

  given Schema[CreateProjectRequest] =
    val base = Schema.derived[CreateProjectRequest]
    base.schemaType match
      case s: SchemaType.SCoproduct[CreateProjectRequest @unchecked] =>
        val pkg = "ru.tpu.project.core.service.project.CreateProjectRequest"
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
