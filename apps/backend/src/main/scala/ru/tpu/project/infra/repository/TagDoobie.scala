package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import doobie.*
import doobie.Transactor
import doobie.implicits.*

import ru.tpu.project.core.algebra.repository.tag.TagRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.tag.TagGroupId

object TagDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): TagRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new TagRepository[F]:
      override def findAll: EitherT[F, RepositoryError, List[ProjectTag]] =
        runDoobie(
          sql"""
            SELECT tag_id, tag_name, group_id
            FROM tags
            ORDER BY tag_name
          """.query[(String, String, String)]
            .map { case (id, name, groupId) =>
              ProjectTag(ProjectTagId.unsafe(id), SafeString.trust(name), TagGroupId.unsafe(groupId))
            }
            .to[List]
        )

      override def findById(id: ProjectTagId): EitherT[F, RepositoryError, Option[ProjectTag]] =
        runDoobie(
          sql"""
            SELECT tag_id, tag_name, group_id
            FROM tags
            WHERE tag_id = ${id.value}
            LIMIT 1
          """.query[(String, String, String)]
            .map { case (tagId, name, groupId) =>
              ProjectTag(ProjectTagId.unsafe(tagId), SafeString.trust(name), TagGroupId.unsafe(groupId))
            }
            .option
        )

      override def create(tag: ProjectTag): EitherT[F, RepositoryError, Int] = runDoobie(
        sql"""
          INSERT INTO tags (tag_id, tag_name, group_id)
          VALUES (${tag.tagId.value}, ${tag.tagName.value}, ${tag.groupId.value})
        """.update.run
      )

      override def update(tag: ProjectTag): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE tags
            SET tag_name = ${tag.tagName.value}, group_id = ${tag.groupId.value}
            WHERE tag_id = ${tag.tagId.value}
          """.update.run
        )

      override def delete(id: ProjectTagId): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            DELETE FROM tags
            WHERE tag_id = ${id.value}
          """.update.run
        )
