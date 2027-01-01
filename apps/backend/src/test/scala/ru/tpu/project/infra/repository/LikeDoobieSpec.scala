package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite

import java.sql.DriverManager
import java.time.Instant

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.user.UserId

class LikeDoobieSpec extends CatsEffectSuite:
  test("unlike is idempotent and keeps archived likes out of both lists without erasing history"):
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val repo = LikeDoobie.impl[IO](xa)
      val user = UserId(10)
      val active = ProjectId.unsafe("live0001")
      val archived = ProjectId.unsafe("old00001")
      for
        _ <- sql"""
          SET search_path = pg_temp;
          CREATE TEMP TABLE projects (project_id text PRIMARY KEY, deleted_at timestamptz);
          CREATE TEMP VIEW active_projects AS SELECT * FROM projects WHERE deleted_at IS NULL;
          CREATE TEMP TABLE project_likes (
            project_id text, user_id int, liked_at timestamptz, PRIMARY KEY (project_id, user_id)
          );
          INSERT INTO projects VALUES ('live0001', NULL), ('old00001', NULL)
        """.update.run.transact(xa)
        _ <- repo.like(active, user, Instant.EPOCH).value.assertEquals(Right(()))
        _ <- repo.like(archived, user, Instant.EPOCH).value.assertEquals(Right(()))
        _ <- sql"UPDATE projects SET deleted_at = now() WHERE project_id = $archived".update.run.transact(xa)
        _ <- repo.findAllLikedIds(user, 0, 20).value.assertEquals(Right((List(active), 1L)))
        _ <- repo.likedProjectIds(user, List(archived, active)).value.assertEquals(Right(Set(active)))
        _ <- repo.unlike(archived, user).value.assertEquals(Right(()))
        _ <- repo.unlike(archived, UserId(11)).value.assertEquals(Right(()))
        _ <- repo.unlike(active, user).value.assertEquals(Right(()))
        _ <- repo.unlike(active, user).value.assertEquals(Right(()))
        _ <- sql"SELECT project_id FROM project_likes".query[ProjectId].unique.transact(xa).assertEquals(archived)
      yield ()
