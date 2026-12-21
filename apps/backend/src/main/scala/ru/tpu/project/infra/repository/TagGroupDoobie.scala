package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import doobie.*
import doobie.Transactor
import doobie.implicits.*

import ru.tpu.project.core.algebra.repository.tag.TagGroupRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.TagGroup
import ru.tpu.project.core.domain.project.tag.TagGroupId

object TagGroupDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): TagGroupRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new TagGroupRepository[F]:
      override def findAll: EitherT[F, RepositoryError, List[TagGroup]] =
        runDoobie(
          sql"""
            SELECT group_id, group_name
            FROM tag_groups
            ORDER BY group_name
          """.query[(String, String)]
            .map { case (id, name) => TagGroup(TagGroupId.unsafe(id), SafeString.trust(name)) }
            .to[List]
        )

      override def findById(id: TagGroupId): EitherT[F, RepositoryError, Option[TagGroup]] =
        runDoobie(
          sql"""
            SELECT group_id, group_name
            FROM tag_groups
            WHERE group_id = ${id.value}
            LIMIT 1
          """.query[(String, String)]
            .map { case (groupId, name) => TagGroup(TagGroupId.unsafe(groupId), SafeString.trust(name)) }
            .option
        )

      override def create(group: TagGroup): EitherT[F, RepositoryError, Int] = runDoobie(
        sql"""
          INSERT INTO tag_groups (group_id, group_name)
          VALUES (${group.groupId.value}, ${group.groupName.value})
        """.update.run
      )

      override def update(group: TagGroup): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE tag_groups
            SET group_name = ${group.groupName.value}
            WHERE group_id = ${group.groupId.value}
          """.update.run
        )

      override def delete(id: TagGroupId): EitherT[F, RepositoryError, Int] =
        runDoobie(
          for {
            _ <- sql"SELECT 1 FROM tag_groups WHERE group_id = ${id.value} FOR UPDATE".query[Int].option
            hasTags <- sql"""
              SELECT EXISTS(
                SELECT 1 FROM tags WHERE group_id = ${id.value}
              )
            """.query[Boolean].unique
            res <- if (hasTags) {
              FC.pure(Left(RepositoryError.Conflict("CONFLICT", "A non-empty tag group cannot be deleted")))
            } else {
              sql"""
                DELETE FROM tag_groups
                WHERE group_id = ${id.value}
              """.update.run.map(Right(_))
            }
          } yield res

        ).flatMap(EitherT.fromEither(_))
