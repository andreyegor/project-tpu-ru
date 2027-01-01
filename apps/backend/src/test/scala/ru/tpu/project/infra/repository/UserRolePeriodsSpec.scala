package ru.tpu.project.infra.repository

import cats.effect.IO
import cats.effect.Resource
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite
import scala.io.Source
import scala.util.Using

import java.sql.DriverManager

import ru.tpu.project.core.algebra.repository.user.RoleChange
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin

class UserRolePeriodsSpec extends CatsEffectSuite:
  test("only current assignments grant access across synchronization, revocation and regrant"):
    assume(sys.env.contains("ROLE_TEST_JDBC_URL"), "requires a local PostgreSQL connection")
    Resource.fromAutoCloseable(IO.blocking(DriverManager.getConnection(sys.env("ROLE_TEST_JDBC_URL")))).use: connection =>
      val schema = "role_test_" + java.util.UUID.randomUUID().toString.replace("-", "")
      def execute(sql: String): IO[Unit] = IO.blocking:
        Using.resource(connection.createStatement()): statement =>
          statement.execute(sql)
          ()
      val xa = Transactor.fromConnection[IO](connection, None)
      val repo = UserDoobie.impl[IO](xa)
      val user = UserId(2)
      val manual = RoleChange.Manual(UserId(1))
      def canManage = repo.findCapabilities(user).value.map(_.map(_.contains(UserCapability.CanManageRoles)))
      def periods = sql"""
        SELECT grant_source, granted_by, revoke_source, revoked_by, revoked_at IS NULL
        FROM user_role_periods WHERE user_id = 2 AND role_id = 1 ORDER BY period_id
      """.query[(String, Option[Int], Option[String], Option[Int], Boolean)].to[List].transact(xa)

      val migration = Using.resource(Source.fromResource("db/migration/V15__user_role_periods.sql"))(_.mkString)
      val isolated = Resource.make(execute(s"CREATE SCHEMA $schema"))(_ => execute(s"DROP SCHEMA $schema CASCADE"))
      isolated.use: _ =>
        for
          _ <- execute(s"""
              SET search_path = $schema;
              CREATE TABLE users(user_id int, excluded_capabilities text[]);
              CREATE TABLE user_roles_catalog(role_id int, role_name text);
              CREATE TABLE user_roles(user_id int, role_id int, PRIMARY KEY(user_id, role_id));
              CREATE TABLE user_roles_schools(user_id int, role_id int);
              CREATE TABLE user_roles_projects(user_id int, role_id int);
              INSERT INTO users VALUES (2, '{}');
              INSERT INTO user_roles_catalog VALUES (1, 'Admin');
              INSERT INTO user_roles VALUES (3, 1);
            """ + migration)
          _ <- sql"SELECT granted_at IS NULL AND grant_source = 'legacy' FROM user_role_periods"
            .query[Boolean].unique.transact(xa).assertEquals(true)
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
