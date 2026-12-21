package ru.tpu.project.core.domain.score

import io.circe.syntax.*
import munit.FunSuite

import ru.tpu.project.core.Fixtures.hours

class StudentWalletSpec extends FunSuite:
  private def score(n: Int): ScoreAmount = ScoreAmount.fromInt(n).fold(throw _, identity)
  private def wallet(target: Int, discipline: Int, store: Int): StudentWallet =
    StudentWallet.create(score(target), score(discipline), score(store)).fold(throw _, identity)

  test("score arithmetic preserves the non-negative invariant"):
    assertEquals(ScoreAmount.fromInt(-1).left.map(_.code), Left("INVALID_SCORE"))
    assertEquals(score(8) - score(9), ScoreAmount.fromInt(-1))
    assertEquals(score(8) - score(8), Right(ScoreAmount.Zero))
    assertEquals(score(8) + ScoreAmount.fromWorkHours(hours(40)), score(48))
    assert((-1).asJson.as[ScoreAmount].isLeft)
    assertEquals(StudentWallet.create(score(59), score(60), score(0)).left.map(_.code), Left("INVALID_WALLET_SCORES"))

  List(
    (0, 0, 0, 0, 0),
    (10, 3, 20, 30, 3),
    (55, 2, 5, 60, 2),
    (59, 2, 40, 60, 41),
    (60, 2, 8, 60, 10)
  ).foreach: (discipline, store, earned, expectedDiscipline, expectedStore) =>
    test(s"credit $earned hours to discipline=$discipline and store=$store"):
      val updated = wallet(60, discipline, store).addEarnedHours(score(earned))
      assertEquals(updated, wallet(60, expectedDiscipline, expectedStore))
      assertEquals(updated.asJson.as[StudentWallet], Right(updated))

  test("splitting a credit across weeks conserves total points and honours a non-default target"):
    val initial = wallet(100, 79, 10)
    val chunks = List(0, 7, 15, 40)
    val result = chunks.foldLeft(initial)((w, n) => w.addEarnedHours(score(n)))
    assertEquals(result, initial.addEarnedHours(score(chunks.sum)))
    assertEquals(result, wallet(100, 100, 51))
