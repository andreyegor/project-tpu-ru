package ru.tpu.project.core.domain.project.sprint

import io.circe.parser.decode
import io.circe.syntax.*
import munit.FunSuite
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult

import java.time.YearMonth

import ru.tpu.project.core.domain.project.sprint.dto.SubmitSprintHoursPayload

class SprintSpec extends FunSuite:
  List(
    ("2023-02", 14, 28),
    ("2024-02", 14, 29),
    ("2024-04", 15, 30),
    ("2024-12", 15, 31)
  ).foreach: (month, split, end) =>
    test(s"$month is partitioned into two contiguous sprints with stable IDs"):
      val ym = YearMonth.parse(month)
      val (first, second) = Sprint.calculateDefaultSprints(ym).fold(throw _, identity)
      assertEquals((first.startDate, first.endDate), (ym.atDay(1), ym.atDay(split)))
      assertEquals((second.startDate, second.endDate), (first.endDate.plusDays(1), ym.atDay(end)))
      assertEquals(first.sprintId.value, month.replace("-", "") + "_S1")
      assertEquals(second.sprintId.value, month.replace("-", "") + "_S2")
      assertEquals(decode[List[Sprint]](List(first, second).asJson.noSpaces), Right(List(first, second)))

  test("a single day is allowed but an inverted date range is rejected"):
    val day = YearMonth.of(2024, 2).atEndOfMonth()
    val id = SprintId.unsafe("202402_S2")
    assert(Sprint.create(id, day, day).isRight)
    assertEquals(Sprint.create(id, day, day.minusDays(1)).left.map(_.code), Left("INVALID_SPRINT_DATES"))

  test("path and JSON sprint identifiers enforce the same format"):
    val codec = summon[Codec[String, SprintId, CodecFormat.TextPlain]]
    List("20241_S1", "202401_S3", "202401_s1", "202401_S1 ", "").foreach: value =>
      assert(SprintId.fromString(value).isEmpty)
      assert(codec.decode(value).isInstanceOf[DecodeResult.Error])
      assert(value.asJson.as[SprintId].isLeft)
      intercept[IllegalArgumentException](SprintId.unsafe(value))
    val valid = SprintId.unsafe("202412_S2")
    assertEquals(codec.decode(codec.encode(valid)), DecodeResult.Value(valid))

  test("timesheet payload accepts zero and forty hours, rejecting invalid weeks and partial records"):
    def parse(week: Int, hours: String) =
      decode[SubmitSprintHoursPayload](s"""{"records":[{"studentId":11,"weekNumber":$week,"hours":$hours}]}""")
    List((1, "0"), (2, "40")).foreach: (week, amount) =>
      val record = parse(week, amount).fold(throw _, identity).records.head
      assertEquals(record.weekNumber.value, week)
      assertEquals(record.hours.value, amount.toInt)
    List((0, "0"), (3, "1"), (1, "-1"), (2, "41"), (1, "0.5"), (2, "null")).foreach: (week, amount) =>
      assert(parse(week, amount).isLeft, s"week=$week, hours=$amount")
    assert(decode[SubmitSprintHoursPayload]("""{"records":[{"studentId":1,"weekNumber":1}]}""").isLeft)

  test("grading states round-trip through query and JSON codecs and reject unknown states"):
    val codec = summon[Codec[String, GradingState, CodecFormat.TextPlain]]
    GradingState.values.foreach: state =>
      assertEquals(codec.decode(state.str.toLowerCase(java.util.Locale.ROOT)), DecodeResult.Value(state))
      assertEquals(state.asJson.as[GradingState], Right(state))
    assert(codec.decode("unknown").isInstanceOf[DecodeResult.Error])
    assert("unknown".asJson.as[GradingState].isLeft)
