package ru.tpu.project.core.domain

import io.circe.Decoder
import io.circe.Encoder
import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import org.http4s.QueryParamDecoder
import org.http4s.QueryParameterValue
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult

import java.time.Instant

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.domain.common.id.NanoId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.project.sprint.dto.*
import ru.tpu.project.core.domain.score.*
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.service.project.UpdateProjectRequest

class HttpCodecsSpec extends FunSuite:
  private def roundTrip[A: Encoder: Decoder](value: A)(using munit.Location): Json =
    val json = value.asJson
    assertEquals(json.as[A], Right(value))
    json

  private def url[A](value: A, expected: String, invalid: String*)(using codec: Codec[String, A, CodecFormat.TextPlain], loc: munit.Location): Unit =
    assertEquals(codec.encode(value), expected)
    assertEquals(codec.decode(expected), DecodeResult.Value(value))
    invalid.foreach(s => assert(codec.decode(s).isInstanceOf[DecodeResult.Failure], s))

  test("NanoId accepts the URL alphabet, rejects malformed length and unsupported characters"):
    val id = NanoId.unsafe[8]("_abc-012")
    val invalid = List("_abc-01", "_abc-0123", "_abc+012", "пример12")
    url(id, "_abc-012", invalid*)
    assertEquals("_abc-012".asJson.as[NanoId[8]], Right(id))
    invalid.foreach(s => assert(s.asJson.as[NanoId[8]].isLeft, s))

  test("user IDs are decimal query values and JSON keys, invalid keys fail the entire map"):
    val decoder = QueryParamDecoder[UserId]
    url(studentId, "30", "1.5", "2147483648")
    assertEquals(decoder.decode(QueryParameterValue("30")).toOption, Some(studentId))
    assert(decoder.decode(QueryParameterValue("abc")).isInvalid)
    val map = roundTrip(Map(studentId -> 12, adminId -> 0))
    assertEquals(map.hcursor.get[Int]("30"), Right(12))
    assert(map.mapObject(_.add("abc", 9.asJson)).as[Map[UserId, Int]].isLeft)

  test("project filters, grading states and study years retain their public spellings"):
    ProjectType.values.foreach(t => url(t, t.str, "unknown"))
    ProjectStatus.values.foreach: s =>
      url(s, s.str, "unknown")
      assertEquals(roundTrip(s), s.str.asJson)
    GradingState.values.foreach: s =>
      url(s, s.str, "unknown")
      assertEquals(roundTrip(s), s.str.asJson)
    Course.values.foreach(c => assertEquals(roundTrip(c), c.name.asJson))
    assert("3 магистратура".asJson.as[Course].isLeft)
    assert("unknown".asJson.as[GradingState].isLeft)
    assert("unknown".asJson.as[ProjectStatus].isLeft)

  test("a partial project update needs a discriminator even when only the title changes"):
    val title = project.meta.title
    val requests = List[(String, UpdateProjectRequest)](
      "Study" -> UpdateProjectRequest.Study(title = Some(title)),
      "Case" -> UpdateProjectRequest.Case(title = Some(title)),
      "Real" -> UpdateProjectRequest.Real(title = Some(title))
    )
    val fields = Json.obj("title" -> title.asJson)
    assert(fields.as[UpdateProjectRequest].isLeft)
    requests.foreach: (kind, request) =>
      val patch = roundTrip(request).deepDropNullValues
      assertEquals(patch, fields.mapObject(_.add("type", kind.asJson)))
      assertEquals(patch.as[UpdateProjectRequest], Right(request))
      assertEquals(request.toDetailsUpdate, None)

  test("hours submission rejects the entire batch if even one week or amount is invalid"):
    url(WeekNumber.First, "1", "0", "3")
    url(WeekNumber.Second, "2", "1.5")
    url(hours(0), "0", "-1")
    url(hours(40), "40", "41")
    val records = List(
      StudentHoursInput(studentId, WeekNumber.First, hours(0)),
      StudentHoursInput(studentId, WeekNumber.Second, hours(40))
    )
    val payload = roundTrip(SubmitSprintHoursPayload(records))
    List("weekNumber" -> 0, "weekNumber" -> 3, "hours" -> -1, "hours" -> 41).foreach: (field, value) =>
      val invalid = payload.hcursor.downField("records").downN(1).downField(field).set(value.asJson).top.get
      assert(invalid.as[SubmitSprintHoursPayload].isLeft, invalid)

  test("zero hours and a missing assessment are distinguishable in both grading responses"):
    val weeks = List(
      WeekGradingStatus(WeekNumber.First, Some(hours(0)), GradingState.Closed),
      WeekGradingStatus(WeekNumber.Second, None, GradingState.Open)
    )
    val status = roundTrip(SprintGradingStatusResponse(first.sprintId, GradingState.Open, List(StudentGradingStatus(studentId, "Алексей", weeks))))
    assertEquals(status.findAllByKey("hours"), List(0.asJson, Json.Null))
    val sprint = StudentSprintHoursSummary(first.sprintId, List(Some(hours(0)), None), 0)
    val totals = roundTrip(ProjectTimesheetSummaryResponse(projectId, List(StudentTimesheetSummary(studentId, "Алексей", 0, List(sprint)))))
    assertEquals(totals.findAllByKey("hoursByWeeks"), List(Json.arr(0.asJson, Json.Null)))

  test("wallet history retains the transaction origin, student and direction"):
    val amount = ScoreAmount.fromWorkHours(hours(10))
    url(amount, amount.value.toString, "-1")
    val credit = ScoreTransaction(TransactionId.random, studentId, amount, true, TransactionType.EarnedFromSprint(first.sprintId, projectId, WeekNumber.First), Instant.EPOCH)
    val debit = credit.copy(id = TransactionId.random, isCredit = false, transactionType = TransactionType.AdminAdjustment("Исправление", adminId))
    val history = roundTrip(List(credit, debit))
    assertEquals(history.findAllByKey("isCredit"), List(true.asJson, false.asJson))
    assertEquals(history.findAllByKey("adminId"), List(adminId.asJson))
    assertEquals(history.findAllByKey("sprintId"), List(first.sprintId.asJson))
