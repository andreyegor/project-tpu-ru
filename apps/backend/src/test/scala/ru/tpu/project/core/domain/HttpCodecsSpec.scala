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
import sttp.tapir.Schema
import sttp.tapir.SchemaType

import java.time.Instant

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.client.search.SearchSort
import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.common.id.NanoId
import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.complaint.ComplaintId
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId
import ru.tpu.project.core.domain.project.proposal.*
import ru.tpu.project.core.domain.project.role.*
import ru.tpu.project.core.domain.project.role.application.*
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.project.sprint.dto.*
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectDetailsUpdate
import ru.tpu.project.core.domain.score.*
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMeta
import ru.tpu.project.core.domain.user.UserRoleTypeSkills
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.service.application.ApplicationListMode
import ru.tpu.project.core.service.project.UpdateProjectRequest
import ru.tpu.project.infra.crypto.Sha256Hasher

class HttpCodecsSpec extends FunSuite:
  private def roundTrip[A: Encoder: Decoder](value: A)(using munit.Location): Json =
    val json = value.asJson
    assertEquals(json.as[A], Right(value))
    json

  private def objectContract[A: Encoder: Decoder](value: A)(using schema: Schema[A], loc: munit.Location): Json =
    val json = roundTrip(value)
    val fields = json.asObject.getOrElse(fail(s"Expected an object, got $json")).keys.toSet
    schema.schemaType match
      case product: SchemaType.SProduct[?] =>
        assertEquals(product.fields.map(_.name.encodedName).toSet, fields)
      case _ => fail(s"Expected a product schema for $fields")
    assertEquals(schema.applyValidation(value), Nil)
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
    val payload = objectContract(SubmitSprintHoursPayload(records))
    List("weekNumber" -> 0, "weekNumber" -> 3, "hours" -> -1, "hours" -> 41).foreach: (field, value) =>
      val invalid = payload.hcursor.downField("records").downN(1).downField(field).set(value.asJson).top.get
      assert(invalid.as[SubmitSprintHoursPayload].isLeft, invalid)

  test("zero hours and a missing assessment are distinguishable in both grading responses"):
    val weeks = List(
      WeekGradingStatus(WeekNumber.First, Some(hours(0)), GradingState.Closed),
      WeekGradingStatus(WeekNumber.Second, None, GradingState.Open)
    )
    val status = objectContract(SprintGradingStatusResponse(first.sprintId, GradingState.Open, List(StudentGradingStatus(studentId, "Алексей", weeks))))
    assertEquals(status.findAllByKey("hours"), List(0.asJson, Json.Null))
    val sprint = StudentSprintHoursSummary(first.sprintId, List(Some(hours(0)), None), 0)
    val totals = objectContract(ProjectTimesheetSummaryResponse(projectId, List(StudentTimesheetSummary(studentId, "Алексей", 0, List(sprint)))))
    assertEquals(totals.findAllByKey("hoursByWeeks"), List(Json.arr(0.asJson, Json.Null)))

  test("wallet history retains the transaction origin, student and direction"):
    val amount = ScoreAmount.fromWorkHours(hours(10))
    url(amount, amount.value.toString, "-1")
    val credit = ScoreTransaction(TransactionId.random, studentId, amount, true, TransactionType.EarnedFromSprint(first.sprintId, projectId, WeekNumber.First), Instant.EPOCH)
    val debit = credit.copy(id = TransactionId.random, isCredit = false, transactionType = TransactionType.AdminAdjustment("Исправление", adminId))
    val history = Json.arr(objectContract(credit), objectContract(debit))
    assertEquals(history.findAllByKey("isCredit"), List(true.asJson, false.asJson))
    assertEquals(history.findAllByKey("adminId"), List(adminId.asJson))
    assertEquals(history.findAllByKey("sprintId"), List(first.sprintId.asJson))

  test("short project and complaint IDs cannot be substituted for long catalogue and application IDs"):
    val short = "abc01-_X"
    val long = short * 2
    def check[A: Encoder: Decoder](read: String => Option[A], good: String, wrongLength: String)(using munit.Location): Unit =
      assertEquals(roundTrip(read(good).get), good.asJson)
      assertEquals(read(wrongLength), None)
      assertEquals(read(good.dropRight(1) + "!"), None)
    check(ProjectId.fromString, short, long)
    check(ComplaintId.fromString, short, long)
    check(ProjectCheckpointId.fromString, long, short)
    check(ProposalId.fromString, long, short)
    check(TransactionId.fromString, long, short)
    check(PlatformId.fromString, long, short)
    check(ProjectRoleApplicationId.fromString, long, short)
    check(SkillId.fromString, long, short)
    url(PlatformId.unsafe(long), long, short, long + "a")
    url(ProjectRoleTypeId.unsafe(long), long, short, long + "a")
    url(TransactionId.unsafe(long), long)

  test("query and JSON decoders agree on application status and type"):
    val decoder = QueryParamDecoder[ProjectRoleApplicationStatus]
    ProjectRoleApplicationStatus.values.foreach: status =>
      url(status, status.name, "Withdrawn")
      assertEquals(decoder.decode(QueryParameterValue(status.name)).toOption, Some(status))
      assertEquals(roundTrip(status), status.name.asJson)
    assert(decoder.decode(QueryParameterValue("Withdrawn")).isInvalid)
    assert("Withdrawn".asJson.as[ProjectRoleApplicationStatus].isLeft)
    ProjectRoleApplicationType.values.foreach: kind =>
      url(kind, kind.name, "Unknown")
      assertEquals(roundTrip(kind), kind.name.asJson)
    assert("Unknown".asJson.as[ProjectRoleApplicationType].isLeft)
    ApplicationListMode.values.foreach(mode => url(mode, mode.toString, "All"))

  test("search sorting, platform and proposal filters reject unrecognised values"):
    url(SearchSort.CreatedAtAsc, "created_asc", "createdAt")
    url(SearchSort.CreatedAtDesc, "created_desc", "desc")
    url(SearchSort.Relevance, "relevance", "")
    PlatformCategory.values.foreach: category =>
      url(category, category.toString, "Git")
      assertEquals(roundTrip(category), category.toString.asJson)
    ProposalStatus.values.foreach: status =>
      url(status, status.str, "Closed")
      assertEquals(ProposalStatus.fromString(status.str.toLowerCase(java.util.Locale.ROOT)), Some(status))
      assertEquals(roundTrip(status), status.str.asJson)
    assert("Unknown".asJson.as[ProposalStatus].isLeft)
    assert("Git".asJson.as[PlatformCategory].isLeft)

  test("session token codecs preserve values and refresh checks match only the original session"):
    given Hasher = Sha256Hasher.impl
    val token = SessionRefreshToken("fixture-refresh")
    val access = SessionAccessToken("fixture-access")
    val stored = token.hash
    assert(token.verify(stored))
    assert(!SessionRefreshToken("other").verify(stored))
    assertEquals(roundTrip(token), token.value.asJson)
    assertEquals(roundTrip(access), access.value.asJson)
    url(token, token.value)
    url(access, access.value)

  test("profile contacts and skills preserve nested role IDs and reject malformed links"):
    val role = project.roles.head.roleType
    val skill = Skill(SkillId.random, SafeString.unsafe("Scala"), role.id)
    val profile = student.meta.copy(
      portfolioLink = Some(Link.unsafe("https://example.org/work")),
      skills = List(UserRoleTypeSkills(role.id, role.name, List(skill)))
    )
    val encoded = roundTrip(profile)
    assertEquals(encoded.findAllByKey("skillId"), List(skill.skillId.asJson))
    assert(encoded.mapObject(_.add("portfolioLink", "ftp://example.org/work".asJson)).as[UserMeta].isLeft)
    val _ = intercept[IllegalArgumentException](Link.unsafe("ftp://example.org/work"))
    val _ = intercept[IllegalArgumentException](Email.unsafe("not an email"))

  test("a role accepts a full minimum and rejects a minimum above its capacity"):
    val role = project.roles.head
    val valid = ProjectRole.create(role.roleId, role.roleType, 1, 1, role.places, role.skills).toOption.get
    val encoded = objectContract(valid)
    assertEquals(encoded.findAllByKey("places"), List(Json.arr(studentId.asJson)))
    val invalid = ProjectRole.create(role.roleId, role.roleType, 1, 2, role.places, role.skills)
    assertEquals(invalid.left.map(_.code), Left("INVALID_ROLE"))

  test("sprint and override timestamps survive JSON with the deadlines and granting administrator intact"):
    val grant = ProjectOverride(projectId, Instant.parse("2028-03-10T12:30:00Z"), adminId, Instant.parse("2028-02-25T12:30:00Z"))
    assertEquals(objectContract(grant).hcursor.get[String]("allowedUntil"), Right("2028-03-10T12:30:00Z"))
    assertEquals(objectContract(second).hcursor.get[String]("endDate"), Right("2024-02-29"))
    val target = ScoreAmount.fromInt(60).toOption.get
    val balance = StudentWallet.create(target, target, ScoreAmount.fromInt(3).toOption.get).toOption.get
    assertEquals(objectContract(balance).hcursor.get[Int]("storeCurrency"), Right(3))

  private def patch(kind: String, meta: Json): Json =
    Json.obj("type" -> kind.asJson, "prdMeta" -> meta)

  private def details(kind: String, meta: Json)(using munit.Location): DtoProjectDetailsUpdate =
    val body = patch(kind, meta)
    val request = body.as[UpdateProjectRequest].fold(e => fail(e.getMessage), identity)
    assertEquals(roundTrip(request).deepDropNullValues, body)
    request.toDetailsUpdate.getOrElse(fail(s"Missing $kind metadata"))

  test("study project edits preserve the goal and up to six key features"):
    def meta(length: Int, count: Int) = Json.obj(
      "prerequisites" -> ("p" * length).asJson,
      "projectGoal" -> ("g" * 100).asJson,
      "keyFunctionality" -> List.fill(count)("f" * 30).asJson
    )
    List(meta(200, 0), meta(600, 6)).foreach: input =>
      details("Study", input) match
        case DtoProjectDetailsUpdate.Study(value) => assertEquals(objectContract(value), input)
        case other => fail(s"Wrong project type $other")
    List(meta(199, 1), meta(601, 1), meta(300, 7)).foreach: invalid =>
      assert(patch("Study", invalid).as[UpdateProjectRequest].isLeft)

  private val segment = Json.obj("title" -> "Студенты".asJson, "minAge" -> 18.asJson, "description" -> ("d" * 100).asJson)

  test("case project edits retain one to three audience segments and optional age bounds"):
    def meta(count: Int) = Json.obj(
      "prerequisites" -> ("p" * 200).asJson,
      "audience" -> List.fill(count)(segment).asJson,
      "projectGoal" -> ("g" * 100).asJson,
      "functional" -> List("f" * 50).asJson,
      "problemStatement" -> ("s" * 100).asJson
    )
    List(1, 3).foreach: n =>
      details("Case", meta(n)) match
        case DtoProjectDetailsUpdate.Case(value) =>
          assertEquals(objectContract(value).deepDropNullValues, meta(n))
          assertEquals(objectContract(value.audience.value.head).deepDropNullValues, segment)
        case other => fail(s"Wrong project type $other")
    List(0, 4).foreach(n => assert(patch("Case", meta(n)).as[UpdateProjectRequest].isLeft))

  test("real project edits keep business and technical goals separate and retain the plan order"):
    val meta = Json.obj(
      "productVision" -> ("v" * 100).asJson,
      "audience" -> Json.arr(segment),
      "projectGoal" -> ("g" * 100).asJson,
      "businessGoal" -> ("b" * 100).asJson,
      "functional" -> List("f" * 100).asJson,
      "nonFunctional" -> List("n" * 100).asJson,
      "businessMetrics" -> List("m" * 100).asJson,
      "projectPlan" -> List("a" * 100, "z" * 100).asJson
    )
    details("Real", meta) match
      case DtoProjectDetailsUpdate.Real(value) =>
        assertEquals(value.projectGoal.value, "g" * 100)
        assertEquals(value.businessGoal.value, "b" * 100)
        assertEquals(value.functional.map(_.value), List("f" * 100))
        assertEquals(value.nonFunctional.map(_.value), List("n" * 100))
        assertEquals(value.businessMetrics.map(_.value), List("m" * 100))
        assertEquals(value.projectPlan.map(_.value), List("a" * 100, "z" * 100))
      case other => fail(s"Wrong project type $other")
    assert(patch("Real", meta.mapObject(_.remove("businessGoal"))).as[UpdateProjectRequest].isLeft)
