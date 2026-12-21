package ru.tpu.project.infra.repository

import cats.syntax.all.*
import doobie.ConnectionIO
import doobie.implicits.*

import java.sql.SQLException

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.integration.RepositoryScenarios

trait TransactionScenarios:
  self: RepositoryScenarios =>

  private val firstChange = sql"UPDATE users SET first_name = 'Мария' WHERE user_id = 2".update.run
  private val savedName = sql"SELECT first_name FROM users WHERE user_id = 2".query[String].unique

  scenario("a required field violation is a repository error and rolls back earlier writes"): backend =>
    val run = RunDoobie.impl(backend.xa)
    val invalid = sql"UPDATE users SET last_name = NULL WHERE user_id = 2".update.run
    for
      result <- run(firstChange *> invalid).value
      _ = assert(result.left.exists {
        case e: RepositoryError.NotFound => e.code == "NOT_FOUND" && e.msg.contains("NOT NULL")
        case _ => false
      })
      _ <- assertIO(savedName.transact(backend.xa), "Иван")
    yield ()

  scenario("an unexpected SQL state reaches the caller unchanged and rolls the transaction back"): backend =>
    val run = RunDoobie.impl(backend.xa)
    val failed = sql"SELECT 1 / 0".query[Int].unique
    for
      result <- run(firstChange *> failed).value.attempt
      _ = assert(result.left.exists {
        case sqlError: SQLException => sqlError.getSQLState == "22012"
        case _ => false
      })
      _ <- assertIO(savedName.transact(backend.xa), "Иван")
    yield ()

  scenario("a non-SQL failure aborts all writes and preserves the original exception"): backend =>
    val run = RunDoobie.impl(backend.xa)
    val failure = new IllegalStateException("Cannot construct the new profile")
    for
      result <- run(firstChange *> failure.raiseError[ConnectionIO, Unit]).value.attempt
      _ = assert(result.left.exists(_ eq failure))
      _ <- assertIO(savedName.transact(backend.xa), "Иван")
    yield ()
