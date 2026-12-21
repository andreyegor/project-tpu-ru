package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import doobie.*
import doobie.implicits.*

import ru.tpu.project.core.algebra.repository.skills.SkillsRepository
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId

object SkillsDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): SkillsRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new SkillsRepository[F]:
      override def create(skill: Skill): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            INSERT INTO skills (skill_id, skill_name, role_type_id)
            VALUES (${skill.skillId}, ${skill.skillName.value}, ${skill.roleTypeId.value})
          """.update.run
        )

      override def update(skill: Skill): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE skills
            SET skill_name = ${skill.skillName.value},
                role_type_id = ${skill.roleTypeId.value}
            WHERE skill_id = ${skill.skillId}
          """.update.run
        )

      override def delete(skillId: SkillId): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            DELETE FROM skills
            WHERE skill_id = $skillId
          """.update.run
        )

      override def find(
        query: String,
        roleTypeId: Option[ProjectRoleTypeId],
        offset: Int,
        limit: Int
      ): EitherT[F, RepositoryError, List[Skill]] =
        val normalizedQuery = query.trim
        val roleFilter = roleTypeId.map(rt => fr"role_type_id = ${rt.value}")
        val skillRows: ConnectionIO[List[Skill]] =
          if normalizedQuery.isEmpty then
            (fr"SELECT skill_id, skill_name, role_type_id FROM skills"
              ++ Fragments.whereAndOpt(roleFilter)
              ++ fr"ORDER BY skill_id LIMIT $limit OFFSET $offset")
              .query[Skill].to[List]
          else
            val searchFilter = fr"lower($normalizedQuery) <% lower(skill_id || ' ' || skill_name)"
            for
              _ <- sql"SET LOCAL pg_trgm.word_similarity_threshold = 0.2".update.run
              rows <-
              (fr"SELECT skill_id, skill_name, role_type_id FROM skills"
                ++ Fragments.whereAndOpt(Some(searchFilter), roleFilter)
                ++ fr"""ORDER BY word_similarity(
                     lower($normalizedQuery),
                     lower(skill_id || ' ' || skill_name)
                   ) DESC, skill_id LIMIT $limit OFFSET $offset""")
                .query[Skill].to[List]
            yield rows

        runDoobie(skillRows)

      override def findById(skillId: SkillId): EitherT[F, RepositoryError, Option[Skill]] =
        runDoobie(
          sql"""
            SELECT skill_id, skill_name, role_type_id
            FROM skills
            WHERE skill_id = $skillId
          """.query[Skill].option
        )

      override def findByIds(skillIds: List[SkillId]): EitherT[F, RepositoryError, List[Skill]] =
        NonEmptyList.fromList(skillIds) match
          case None => EitherT.pure(List.empty)
          case Some(nel) =>
            runDoobie(
              (fr"SELECT skill_id, skill_name, role_type_id FROM skills WHERE"
                ++ Fragments.in(fr"skill_id", nel))
                .query[Skill].to[List]
            )
