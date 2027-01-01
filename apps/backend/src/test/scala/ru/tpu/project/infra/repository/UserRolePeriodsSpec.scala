package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.free.connection as FC
import doobie.implicits.*
import munit.CatsEffectSuite
import scala.io.Source
import scala.util.Using

import java.sql.DriverManager
import java.util.UUID

import ru.tpu.project.core.algebra.repository.user.RoleChange
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor

class UserRolePeriodsSpec extends CatsEffectSuite:
  private val manual = RoleChange.Manual(UserId(1))

  private def withRoles(check: Transactor[IO] => IO[Unit]): IO[Unit] =
    val url = sys.env.get("TEST_POSTGRES_URL")
    assume(url.isDefined, "Set TEST_POSTGRES_URL to a local PostgreSQL JDBC URL")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(url.get))).use: connection =>
      val xa = Transactor.fromConnection[IO](connection, None)
      val schema = "role_test_" + UUID.randomUUID().toString.replace("-", "")
      def execute(script: String): IO[Unit] =
        FC.raw { conn =>
          Using.resource(conn.createStatement()): statement =>
            statement.execute(script)
            ()
        }.transact(xa)

      val migration = Using.resource(Source.fromResource("db/migration/V16__user_role_periods.sql"))(_.mkString)
      val isolated = Resource.make(execute(s"CREATE SCHEMA $schema"))(_ => execute(s"DROP SCHEMA $schema CASCADE"))
      isolated.use: _ =>
        execute(s"""
          SET search_path = $schema;
          CREATE TABLE users(user_id int, excluded_capabilities text[]);
          CREATE TABLE user_roles_catalog(role_id int PRIMARY KEY, role_name text);
          CREATE TABLE user_roles(user_id int, role_id int, PRIMARY KEY(user_id, role_id));
          CREATE TABLE user_roles_schools(user_id int, role_id int);
          CREATE TABLE user_roles_projects(user_id int, role_id int);
          INSERT INTO users VALUES (2, '{}'), (3, '{}'), (4, '{}');
          INSERT INTO user_roles_catalog VALUES (1, 'Admin'), (2, 'Mentor'), (3, 'Default');
          INSERT INTO user_roles VALUES (3, 2);
        """ + migration) *> check(xa)

  test("only current assignments grant access across synchronization, revocation and regrant"):
    withRoles: xa =>
      val repo = UserDoobie.impl[IO](xa)
      val user = UserId(2)
      def canManage = repo.findCapabilities(user).value.map(_.map(_.contains(UserCapability.CanManageRoles)))
      def periods = sql"""
        SELECT grant_source, granted_by, revoke_source, revoked_by, revoked_at IS NULL
        FROM user_role_periods WHERE user_id = 2 AND role_id = 1 ORDER BY period_id
      """.query[(String, Option[Int], Option[String], Option[Int], Boolean)].to[List].transact(xa)

      for
        _ <- repo.createOrUpdateRole(Admin(user), manual).value.assertEquals(Right(1))
        _ <- canManage.assertEquals(Right(true))
        _ <- repo.createOrUpdateRole(Admin(user), RoleChange.ProfileSync).value.assertEquals(Right(1))
        _ <- repo.deleteRole(user, Admin, manual).value.assertEquals(Right(1))
        _ <- canManage.assertEquals(Right(false))
        _ <- repo.deleteRole(user, Admin, manual).value.assertEquals(Right(0))
        _ <- repo.createOrUpdateRole(Admin(user), manual).value.assertEquals(Right(1))
        _ <- canManage.assertEquals(Right(true))
        _ <- periods.assertEquals(List(
          ("manual", Some(1), Some("manual"), Some(1), false),
          ("manual", Some(1), None, None, true)
        ))
        _ <- sql"""
          SELECT first.granted_at < first.revoked_at AND first.revoked_at < second.granted_at
          FROM user_role_periods first JOIN user_role_periods second USING (user_id, role_id)
          WHERE first.revoked_at IS NOT NULL AND second.revoked_at IS NULL
        """.query[Boolean].unique.transact(xa).assertEquals(true)
      yield ()

  test("first mentor grants exclude legacy dates and reassignments even without a project"):
    withRoles: xa =>
      val repo = UserDoobie.impl[IO](xa)
      val user = UserId(2)
      val legacy = UserId(3)
      val other = UserId(4)
      for
        _ <- repo.createOrUpdateRole(Mentor(legacy), manual).value.assertEquals(Right(1))
        _ <- sql"SELECT granted_at IS NULL AND grant_source = 'legacy' FROM user_role_periods"
          .query[Boolean].unique.transact(xa).assertEquals(true)
        _ <- repo.createOrUpdateRole(Mentor(user), manual).value.assertEquals(Right(1))
        _ <- repo.createOrUpdateRole(Default(other), RoleChange.Login(other)).value.assertEquals(Right(1))
        _ <- sql"SELECT count(*) FROM user_role_periods WHERE granted_at IS NOT NULL"
          .query[Long].unique.transact(xa).assertEquals(2L)
        // Put both new grants just before the month boundary in Tomsk.
        _ <- sql"UPDATE user_role_periods SET granted_at = '2001-09-30 23:59:59+07' WHERE user_id IN (2,4)"
          .update.run.transact(xa).assertEquals(2)
        _ <- repo.createOrUpdateRole(Mentor(user), manual).value.assertEquals(Right(1))
        _ <- sql"SELECT granted_at = '2001-09-30 23:59:59+07' FROM user_role_periods WHERE user_id = 2"
          .query[Boolean].unique.transact(xa).assertEquals(true)
        _ <- repo.deleteRole(user, Mentor, manual).value.assertEquals(Right(1))
        _ <- repo.createOrUpdateRole(Mentor(user), manual).value.assertEquals(Right(1))
        _ <- repo.deleteRole(legacy, Mentor, manual).value.assertEquals(Right(1))
        _ <- repo.createOrUpdateRole(Mentor(legacy), manual).value.assertEquals(Right(1))
        _ <- sql"""
          SELECT user_id FROM mentor_first_grants
          WHERE granted_at >= '2001-09-01 00:00+07' AND granted_at < '2001-10-01 00:00+07'
        """.query[Int].to[List].transact(xa).assertEquals(List(2))
        _ <- sql"SELECT user_id FROM mentor_first_grants WHERE granted_at IS NULL"
          .query[Int].to[List].transact(xa).assertEquals(List(3))
        _ <- sql"SELECT count(*) FROM mentor_first_grants".query[Long].unique.transact(xa).assertEquals(2L)
      yield ()

  test("login, sync and direct SQL changes keep distinct sources on a reused connection"):
    withRoles: xa =>
      val repo = UserDoobie.impl[IO](xa)
      val user = UserId(2)
      for
        _ <- repo.createOrUpdateRole(Default(user), RoleChange.Login(user)).value.assertEquals(Right(1))
        _ <- repo.deleteRole(user, Default, RoleChange.ProfileSync).value.assertEquals(Right(1))
        _ <- sql"INSERT INTO user_roles VALUES (2, 1)".update.run.transact(xa)
        _ <- sql"UPDATE user_roles SET role_id = 2 WHERE user_id = 2".update.run.transact(xa)
        _ <- sql"UPDATE user_roles SET user_id = user_id WHERE user_id = 2".update.run.transact(xa)
        _ <- sql"""
          SELECT role_id, grant_source, granted_by, revoke_source, revoked_by
          FROM user_role_periods WHERE user_id = 2 ORDER BY period_id
        """.query[(Int, String, Option[Int], Option[String], Option[Int])].to[List].transact(xa).assertEquals(List(
          (3, "login", Some(2), Some("profile_sync"), None),
          (1, "sql", None, Some("sql"), None),
          (2, "sql", None, None, None)
        ))
      yield ()
