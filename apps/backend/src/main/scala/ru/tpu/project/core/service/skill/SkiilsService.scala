package ru.tpu.project.core.service.skill

import cats.data.EitherT
import cats.effect.Sync
import cats.implicits.*
import io.circe.Decoder
import io.circe.Encoder
import io.scalaland.chimney.dsl.*
import sttp.tapir.Schema

import ru.tpu.project.core.algebra.repository.skills.SkillsRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

case class CreateSkillPayload(skillName: SafeString[0, 128], roleTypeId: ProjectRoleTypeId) derives Encoder, Decoder:
  def toSkill =
    this.into[Skill].withFieldConst(_.skillId, SkillId.random).transform

object CreateSkillPayload:
  given Schema[CreateSkillPayload] = Schema.derived

case class CreateSkillOutputPayload(skillId: SkillId) derives Encoder, Decoder

object CreateSkillOutputPayload:
  def fromSkill(skill: Skill): CreateSkillOutputPayload =
    CreateSkillOutputPayload(skill.skillId)
  given Schema[CreateSkillOutputPayload] = Schema.derived

case class UpdateSkillPayload(skillId: SkillId, skillName: SafeString[0, 128], roleTypeId: ProjectRoleTypeId) derives Encoder, Decoder:
  def toSkill =
    this.into[Skill].transform

object UpdateSkillPayload:
  given Schema[UpdateSkillPayload] = Schema.derived

trait SkillsService[F[_]]:
  def createSkill(userId: UserId, createSkillPayload: CreateSkillPayload): EitherT[F, AppError, CreateSkillOutputPayload]
  def updateSkill(userId: UserId, updateSkillPayload: UpdateSkillPayload): EitherT[F, AppError, Unit]
  def deleteSkill(userId: UserId, skillId: SkillId): EitherT[F, AppError, Unit]
  def findSkills(query: String, roleTypeId: Option[ProjectRoleTypeId], offset: Int, limit: Int): EitherT[F, AppError, List[Skill]]
  def findSkill(skillId: SkillId): EitherT[F, AppError, Skill]

object SkillsService:
  def impl[F[_]: Sync](skillsRepo: SkillsRepository[F], checkCapabilities: CheckCapabilities[F]) =
    new SkillsService[F]:
      def createSkill(userId: UserId, createSkillPayload: CreateSkillPayload): EitherT[F, AppError, CreateSkillOutputPayload] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditSkills))
          skill = createSkillPayload.toSkill
          _ <- skillsRepo.create(skill).leftWiden[AppError]
        } yield CreateSkillOutputPayload.fromSkill(skill)

      def updateSkill(userId: UserId, updateSkillPayload: UpdateSkillPayload): EitherT[F, AppError, Unit] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditSkills))
          _ <- skillsRepo.update(updateSkillPayload.toSkill).leftWiden[AppError]
        } yield ()

      def deleteSkill(userId: UserId, skillId: SkillId): EitherT[F, AppError, Unit] =
        for {
          _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanEditSkills))
          _ <- skillsRepo.delete(skillId).leftWiden[AppError]
        } yield ()

      def findSkills(query: String, roleTypeId: Option[ProjectRoleTypeId], offset: Int, limit: Int): EitherT[F, AppError, List[Skill]] =
        skillsRepo.find(query, roleTypeId, offset, limit).leftWiden[AppError]

      def findSkill(skillId: SkillId): EitherT[F, AppError, Skill] =
        skillsRepo.findById(skillId).subflatMap(_.toRight(RepositoryError.NotFound("SKILL_NOT_FOUND", "Skill not found"))).leftWiden[AppError]
