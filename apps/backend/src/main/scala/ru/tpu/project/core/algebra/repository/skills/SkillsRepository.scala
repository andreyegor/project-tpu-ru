package ru.tpu.project.core.algebra.repository.skills

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId

trait SkillsRepository[F[_]]:
  def create(skill: Skill): EitherT[F, RepositoryError, Int]
  def update(skill: Skill): EitherT[F, RepositoryError, Int]
  def delete(skillId: SkillId): EitherT[F, RepositoryError, Int]
  def find(query: String, roleTypeId: Option[ProjectRoleTypeId], offset: Int, limit: Int): EitherT[F, RepositoryError, List[Skill]]
  def findById(skillId: SkillId): EitherT[F, RepositoryError, Option[Skill]]
  def findByIds(skillIds: List[SkillId]): EitherT[F, RepositoryError, List[Skill]]
