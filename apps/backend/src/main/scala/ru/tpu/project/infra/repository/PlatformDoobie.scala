package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import doobie.*
import doobie.Transactor
import doobie.implicits.*

import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId

object PlatformDoobie:
  private def toPlatform(id: String, name: String, category: String): Platform =
    Platform(
      PlatformId.unsafe(id),
      SafeString.trust(name),
      PlatformCategory.fromString(category).getOrElse(
        throw new IllegalStateException(s"Unknown platform category in DB: $category")
      )
    )

  def impl[F[_]: Async](xa: Transactor[F]): PlatformRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new PlatformRepository[F]:
      override def findAll: EitherT[F, RepositoryError, List[Platform]] =
        runDoobie(
          sql"""
            SELECT platform_id, name, category
            FROM platforms
            ORDER BY category, name
          """.query[(String, String, String)]
            .map(toPlatform.tupled)
            .to[List]
        )

      override def findByCategory(category: PlatformCategory): EitherT[F, RepositoryError, List[Platform]] =
        runDoobie(
          sql"""
            SELECT platform_id, name, category
            FROM platforms
            WHERE category = ${category.toString}
            ORDER BY name
          """.query[(String, String, String)]
            .map(toPlatform.tupled)
            .to[List]
        )

      override def findById(id: PlatformId): EitherT[F, RepositoryError, Option[Platform]] =
        runDoobie(
          sql"""
            SELECT platform_id, name, category
            FROM platforms
            WHERE platform_id = ${id.value}
            LIMIT 1
          """.query[(String, String, String)]
            .map(toPlatform.tupled)
            .option
        )

      override def findByIds(ids: List[PlatformId]): EitherT[F, RepositoryError, List[Platform]] =
        NonEmptyList.fromList(ids.map(_.value)) match
          case None => EitherT.pure(List.empty)
          case Some(idsNel) =>
            runDoobie(
              (fr"""
                SELECT platform_id, name, category
                FROM platforms
                WHERE """ ++ Fragments.in(fr"platform_id", idsNel))
                .query[(String, String, String)]
                .map(toPlatform.tupled)
                .to[List]
            )

      override def create(platform: Platform): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            INSERT INTO platforms (platform_id, name, category)
            VALUES (${platform.platformId.value}, ${platform.name.value}, ${platform.category.toString})
          """.update.run
        )

      override def update(platform: Platform): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE platforms
            SET name = ${platform.name.value}, category = ${platform.category.toString}
            WHERE platform_id = ${platform.platformId.value}
          """.update.run
        )

      override def delete(id: PlatformId): EitherT[F, RepositoryError, Int] =
        runDoobie(
          for {
            _ <- sql"SELECT 1 FROM platforms WHERE platform_id = ${id.value} FOR UPDATE".query[Int].option
            inUse <- sql"""
              SELECT EXISTS(
                SELECT 1 FROM project_platform_links WHERE platform_id = ${id.value}
              )
            """.query[Boolean].unique
            res <-
              if inUse then
                FC.pure(Left(RepositoryError.Conflict("CONFLICT", "A platform in use by a project cannot be deleted")))
              else
                sql"DELETE FROM platforms WHERE platform_id = ${id.value}".update.run.map(Right(_))
          } yield res
        ).flatMap(EitherT.fromEither(_))
