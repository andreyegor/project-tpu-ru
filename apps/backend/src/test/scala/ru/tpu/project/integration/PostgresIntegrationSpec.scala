package ru.tpu.project.integration

import cats.effect.IO
import doobie.implicits.*
import io.circe.Json
import io.circe.syntax.*
import org.http4s.*
import org.http4s.Method.*
import org.http4s.Status.*
import org.http4s.circe.*
import org.http4s.implicits.*

import ru.tpu.project.core.service.project.ProjectResponse
import ru.tpu.project.infra.repository.TransactionScenarios
import ru.tpu.project.integration.TestApi.*

class PostgresIntegrationSpec extends RepositoryScenarios with TransactionScenarios with AccessScenarios with ApplicationScenarios:

  scenario("login, rotation and logout persist single-use refresh sessions"): backend =>
    def post(path: Uri, cookies: List[ResponseCookie]) =
      backend.app.run(cookies.foldLeft(Request[IO](POST, path))((req, c) => req.addCookie(c.name, c.content)))
    def active = sql"SELECT count(*) FROM sessions WHERE NOT is_revoked".query[Long].unique.transact(backend.xa)
    for
      _ <- backend.guest.error(GET, "/auth/status", Unauthorized, "AUTHORIZATION_FAILED")
      _ <- backend.guest.error(POST, "/auth/refresh", Forbidden, "INVALID_COOKIE")
      login <- backend.app.run(Request[IO](POST, uri"/auth/login").withEntity(json("""{"code":"local-student","codeVerifier":"test"}""")))
      _ = assertEquals(login.status, Ok)
      _ = assertEquals(login.cookies.map(_.name).toSet, Set("accessToken", "refreshToken"))
      _ = assert(login.cookies.forall(c => c.httpOnly && c.path.contains("/")))
      session <- backend.app.run(login.cookies.foldLeft(Request[IO](GET, uri"/auth/status"))((req, c) => req.addCookie(c.name, c.content)))
      identity <- session.as[Json]
      _ = assertEquals(identity.field[Int]("userID"), 2)
      rotated <- post(uri"/auth/refresh", login.cookies)
      _ = assertEquals(rotated.status, Ok)
      _ = assertNotEquals(rotated.cookies.find(_.name == "refreshToken"), login.cookies.find(_.name == "refreshToken"))
      reused <- post(uri"/auth/refresh", login.cookies)
      _ = assertEquals(reused.status, Forbidden)
      _ <- assertIO(active, 1L)
      logout <- post(uri"/auth/logout", rotated.cookies)
      _ = assertEquals(logout.status, Ok)
      _ = assertEquals(logout.cookies.map(_.maxAge), List(Some(0L), Some(0L)))
      _ <- assertIO(active, 0L)
      after <- post(uri"/auth/refresh", rotated.cookies)
    yield assertEquals(after.status, Forbidden)

  scenario("draft upsert, privacy, deletion and 422 error bodies"): backend =>
    import backend.*
    val path = "/me/projects/draft"
    val draft = json("""{"title":"Витрина","roles":[{"placesCount":3}]}""")
    for
      _ <- guest.error(GET, path, Forbidden, "AUTHORIZATION_FAILED")
      _ <- mentor.error(GET, path, UnprocessableContent, "DRAFT_NOT_FOUND")
      _ <- mentor.request(PUT, path, json("""{"title":"Начало"}"""), NoContent)
      _ <- mentor.request(PUT, path, draft, NoContent)
      read <- mentor.request(GET, path)
      _ = assertEquals(read.field[Json]("data"), draft)
      _ = assert(read.field[String]("updatedAt").nonEmpty)
      _ <- student.error(GET, path, UnprocessableContent, "DRAFT_NOT_FOUND")
      _ <- mentor.request(DELETE, path, status = NoContent)
      _ <- mentor.error(DELETE, path, UnprocessableContent, "DRAFT_NOT_FOUND")
    yield ()

  scenario("a student sees their own score, an administrator can also inspect another balance"): backend =>
    import backend.*
    for
      initial <- student.request(GET, "/users/me/scores")
      _ = assertEquals(initial, json("""{"userId":2,"totalScore":0}"""))
      _ <- student.error(GET, "/users/5/scores", Forbidden, "FORBIDDEN")
      _ <- admin.error(GET, "/users/99/scores", UnprocessableContent, "USER_NOT_FOUND")
      _ <- sql"""INSERT INTO student_score_balances VALUES (2, 60, 60, 7)
        ON CONFLICT (student_id) DO UPDATE SET current_discipline_score = 60, store_currency = 7""".update.run.transact(xa)
      viewed <- admin.request(GET, "/users/2/scores")
    yield assertEquals(viewed, json("""{"userId":2,"totalScore":67}"""))

  scenario("complaint queue is visible only to a moderator, and decisions persist"): backend =>
    import backend.*
    val queue = "/moderation/complaints"
    val decision = json("""{"status":"Resolved"}""")
    for
      _ <- student.error(POST, "/complaints", UnprocessableContent, "TARGET_USER_NOT_FOUND", json("""{"targetUserId":99,"reason":"Ошибка"}"""))
      id <- student.create("/complaints", json("""{"targetUserId":5,"reason":"Не мой профиль"}"""), "id")
      _ <- admin.error(GET, queue, Forbidden, "INSUFFICIENT_CAPABILITY")
      _ <- student.error(PUT, s"$queue/$id", Forbidden, "INSUFFICIENT_CAPABILITY", decision)
      page <- moderator.request(GET, s"$queue?offset=0&limit=1")
      item = page.field[List[Json]]("items").head
      _ = assertEquals(page.field[Int]("total"), 1)
      _ = assertEquals(item.field[String]("id"), id)
      _ = assertEquals(item.field[String]("status"), "Pending")
      _ = assertEquals(item.field[Int]("reporterId"), 2)
      _ = assertEquals(item.field[Int]("targetUserId"), 5)
      _ <- moderator.noContent(PUT, s"$queue/$id", decision)
      empty <- moderator.request(GET, queue)
      stored <- sql"SELECT status, resolved_by, resolved_at IS NOT NULL FROM user_complaints WHERE complaint_id = $id".query[(String, Int, Boolean)].unique.transact(xa)
    yield
      assertEquals(empty.field[Int]("total"), 0)
      assertEquals(empty.field[List[Json]]("items"), Nil)
      assertEquals(stored, ("Resolved", 4, true))

  scenario("tag groups and their tags can be renamed, listed, and removed independently"): backend =>
    import backend.*
    val group = json("""{"groupName":"Языки"}""")
    for
      _ <- student.error(POST, "/tag-groups", Forbidden, "INSUFFICIENT_PERMISSIONS", group)
      groupId <- admin.create("/tag-groups", group, "groupId")
      tagId <- admin.create("/tags", json(s"""{"tagName":"Scala","groupId":"$groupId"}"""), "tagId")
      renamed = json(s"""{"groupId":"$groupId","groupName":"Языки программирования"}""")
      tag = json(s"""{"tagId":"$tagId","tagName":"Scala 3","groupId":"$groupId"}""")
      _ <- admin.noContent(PUT, s"/tag-groups/$groupId", renamed)
      _ <- admin.noContent(PUT, s"/tags/$tagId", tag)
      _ <- assertIO(guest.request(GET, s"/tag-groups/$groupId"), renamed)
      _ <- assertIO(guest.request(GET, "/tag-groups"), Json.arr(renamed))
      _ <- assertIO(guest.request(GET, s"/tags/$tagId"), tag)
      _ <- assertIO(guest.request(GET, "/tags"), Json.arr(renamed.deepMerge(Json.obj("tags" -> Json.arr(tag)))))
      _ <- admin.noContent(DELETE, s"/tags/$tagId")
      _ <- guest.error(GET, s"/tags/$tagId", UnprocessableContent, "TAG_NOT_FOUND")
      _ <- admin.noContent(DELETE, s"/tag-groups/$groupId")
      _ <- guest.error(GET, s"/tag-groups/$groupId", UnprocessableContent, "TAG_GROUP_NOT_FOUND")
    yield ()

  scenario("platform category filtering follows an edit, public reads cannot mutate the catalogue"): backend =>
    import backend.*
    val data = json("""{"name":"Git","category":"Repository"}""")
    for
      _ <- mentor.error(POST, "/platforms", Forbidden, "INSUFFICIENT_PERMISSIONS", data)
      id <- admin.create("/platforms", data, "platformId")
      path = s"/platforms/$id"
      original <- guest.request(GET, path)
      _ = assertEquals(original.field[String]("name"), "Git")
      changed = json(s"""{"name":"Issues","category":"TaskTracker","platformId":"$id"}""")
      _ <- admin.noContent(PUT, path, changed)
      _ <- assertIO(guest.request(GET, path), changed)
      filtered <- guest.request(GET, "/platforms?category=TaskTracker")
      all <- guest.request(GET, "/platforms")
      _ = assertEquals(filtered.asArray.toList.flatMap(_.toList).flatMap(_.field[List[Json]]("platforms")), List(changed))
      _ = assert(all.asArray.exists(_.exists(_.field[String]("category") == "TaskTracker")))
      _ <- admin.noContent(DELETE, path)
      _ <- guest.error(GET, path, UnprocessableContent, "PLATFORM_NOT_FOUND")
    yield ()

  scenario("skill search respects the role filter and references survive renaming the role"): backend =>
    import backend.*
    for
      role <- admin.create("/role-types", json("""{"name":"Разработчик"}"""), "roleTypeId")
      other <- admin.create("/role-types", json("""{"name":"Аналитик"}"""), "roleTypeId")
      id <- admin.create("/skills", json(s"""{"roleTypeId":"$role","skillName":"Scala"}"""), "skillId")
      _ <- admin.noContent(PUT, s"/role-types/$role", json(s"""{"id":"$role","name":"Программист"}"""))
      roles <- guest.request(GET, "/role-types")
      _ = assert(roles.asArray.exists(_.exists(_.field[String]("name") == "Программист")))
      skill = json(s"""{"skillId":"$id","roleTypeId":"$role","skillName":"Scala 3"}""")
      _ <- admin.noContent(PUT, s"/skills/$id", skill)
      _ <- assertIO(guest.request(GET, s"/skills/$id"), skill)
      _ <- assertIO(guest.request(GET, s"/skills?query=Scala&roleType=$role&offset=0&limit=1"), Json.arr(skill))
      _ <- assertIO(guest.request(GET, s"/skills?roleType=$other"), Json.arr())
      _ <- admin.noContent(DELETE, s"/skills/$id")
      _ <- guest.error(GET, s"/skills/$id", UnprocessableContent, "SKILL_NOT_FOUND")
      _ <- admin.noContent(DELETE, s"/role-types/$role")
      remaining <- guest.request(GET, "/role-types")
    yield assertEquals(remaining.asArray.map(_.size), Some(1))

  scenario("partner lookup and search return the created record and a paginated total"): backend =>
    import backend.*
    val data = json("""{"name":"ТПУ","profilePicture":"https://example.org/logo.png"}""")
    for
      id <- admin.create("/partners", data, "partnerId")
      partner <- guest.request(GET, s"/partners/$id")
      page <- guest.request(GET, "/partners?query=%D0%A2%D0%9F%D0%A3&offset=0&limit=1")
      next <- guest.request(GET, "/partners?offset=1&limit=1")
    yield
      assertEquals(partner, data.deepMerge(Json.obj("id" -> Json.fromString(id))))
      assertEquals(page.field[List[Json]]("partners"), List(partner))
      assertEquals(next.field[Int]("total"), 1)
      assertEquals(next.field[List[Json]]("partners"), Nil)

  scenario("checkpoint periods are inclusive, sorted by deadline and checked for overlap on create and update"): backend =>
    import backend.*
    val path = "/projects/checkpoints"
    def period(from: String, to: String) = json(s"""{"checkpoints":[{"title":"Конец","deadline":"$to"},{"title":"Старт","deadline":"$from"}]}""")
    val initial = period("2090-02-01", "2090-02-28")
    val overlap = period("2090-02-28", "2090-03-10")
    for
      _ <- guest.error(GET, s"$path/current", NotFound, "CHECKPOINT_NOT_FOUND")
      id <- admin.create(path, initial, "checkpointId")
      _ <- admin.error(POST, path, Conflict, "CHECKPOINT_OVERLAP", overlap)
      next <- admin.create(path, period("2090-03-01", "2090-03-31"), "checkpointId")
      _ <- admin.error(PUT, s"$path/$next", Conflict, "CHECKPOINT_OVERLAP", overlap)
      _ <- admin.request(PUT, s"$path/$id", period("2090-02-01", "2090-02-25"))
      read <- guest.request(GET, s"$path/$id")
      _ <- assertIO(guest.request(GET, s"$path/current"), read)
      _ = assertEquals(read.field[List[Json]]("checkpoints").map(_.field[String]("deadline")), List("2090-02-01", "2090-02-25"))
      page <- admin.request(GET, s"$path?offset=0&limit=1")
      _ = assertEquals(page.field[Int]("total"), 2)
      _ = assertEquals(page.field[List[Json]]("checkpoints").size, 1)
      _ <- admin.request(DELETE, s"$path/$id")
      _ <- guest.error(GET, s"$path/$id", NotFound, "CHECKPOINT_NOT_FOUND")
      current <- guest.request(GET, s"$path/current")
    yield assertEquals(current.field[String]("id"), next)

  scenario("profile changes preserve unrelated fields, expose linked skills and forbid editing Element"): backend =>
    import backend.*
    val me = "/users/me"
    val picture = json("""{"profilePicture":"https://example.org/avatar.png"}""")
    for
      role <- admin.create("/role-types", json("""{"name":"Дизайнер"}"""), "roleTypeId")
      skill <- admin.create("/skills", json(s"""{"roleTypeId":"$role","skillName":"Figma"}"""), "skillId")
      _ <- student.request(PATCH, me,
        json(s"""{
        "bio":"Проектирую интерфейсы",
        "messengers":{"telegram":"@designer"},
        "skills":[{"roleTypeId":"$role","skillIds":["$skill"]}],
        "portfolioLink":"https://example.org/works"
      }"""))
      _ <- student.request(PUT, s"$me/profilePicture", picture)
      _ <- student.error(PATCH, me, BadRequest, "ELEMENT_READONLY", json("""{"bio":"Ошибка","messengers":{"element":"@other"}}"""))
      profile <- student.request(GET, me)
      meta = profile.field[Json]("meta")
      _ = assertEquals(profile.field[String]("profilePicture"), picture.field[String]("profilePicture"))
      _ = assertEquals(meta.field[String]("bio"), "Проектирую интерфейсы")
      _ = assertEquals(meta.field[String]("portfolioLink"), "https://example.org/works")
      _ = assertEquals(meta.field[Json]("messengers").field[String]("telegram"), "@designer")
      _ = assertEquals(meta.field[List[Json]]("skills").head.field[List[Json]]("skills").head.field[String]("skillId"), skill)
      _ <- student.request(PUT, s"$me/profilePicture", json("""{"profilePicture":null}"""))
      _ <- student.request(PATCH, me, json("""{"skills":[]}"""))
      cleared <- guest.request(GET, "/users/2")
      _ = assertEquals(cleared.field[Option[String]]("profilePicture"), None)
      _ = assertEquals(cleared.field[Json]("meta").field[List[Json]]("skills"), Nil)
      _ = assertEquals(cleared.field[Json]("meta").field[String]("bio"), "Проектирую интерфейсы")
      _ <- guest.error(GET, "/users?limit=51", BadRequest, "INVALID_REQUEST")
      users <- guest.request(GET, "/users?query=local-student&limit=1")
    yield assertEquals(users.field[List[Json]]("users").map(_.field[Int]("userId")), List(2))

  scenario("roles grant and revoke real capabilities while protecting automatic roles and self-administration"): backend =>
    import backend.*
    val path = "/users/2/roles/Mentor"
    def canCreate = student.request(GET, "/users/me").map(_.field[List[String]]("capabilities").contains("CanCreateProjects"))
    for
      _ <- assertIO(canCreate, false)
      _ <- student.error(PUT, path, BadRequest, "INSUFFICIENT_PERMISSIONS", Json.obj())
      _ <- admin.noContent(PUT, path, Json.obj())
      _ <- assertIO(canCreate, true)
      _ <- admin.noContent(DELETE, path)
      _ <- assertIO(canCreate, false)
      _ <- admin.error(DELETE, "/users/2/roles/Student", BadRequest, "AUTO_MANAGED")
      _ <- admin.error(DELETE, "/users/1/roles/Admin", BadRequest, "ADMIN_SUICIDE")
      _ <- admin.error(PUT, "/users/2/roles/Student", BadRequest, "INVALID_BODY", Json.obj())
      _ <- admin.error(PUT, "/users/2/roles/Unknown", BadRequest, "UNKNOWN_ROLE", Json.obj())
      _ <- admin.error(DELETE, "/users/2/roles/Unknown", BadRequest, "UNKNOWN_ROLE")
    yield ()

  List("Study", "Case", "Real").foreach: kind =>
    scenario(s"$kind project creation, detailed edit and deletion preserve related data"): backend =>
      import backend.*
      import ProjectData.*
      val goal = "Обновлённое описание цели, задач и метрик проекта. " * 3
      for
        input <- payload(backend, kind)
        id <- mentor.create("/projects", input, "projectId")
        path = s"/projects/$id"
        card <- mentor.request(GET, path)
        _ = assertEquals(card.field[String]("status"), "Pending")
        _ = assertEquals(card.field[String]("type"), kind)
        _ = assertEquals(card.field[Int]("ownerId"), 3)
        decoded <- IO.fromEither(card.as[ProjectResponse])
        _ = assertEquals(decoded.asJson.deepDropNullValues, card.deepDropNullValues)
        _ = assertEquals(card.field[Json]("prdMeta"), input.field[Json]("prdMeta"))
        _ = assertEquals(card.field[List[Json]]("roles").head.field[List[Json]]("skills").head.field[String]("skillName"), "Scala")
        _ = assertEquals(card.field[Json]("customCheckpoints"), input.field[Json]("customCheckpoints"))
        _ = assertEquals(card.field[Json]("taskTracker"), input.field[Json]("taskTracker"))
        patch = json(s"""{"type":"$kind","title":"$updatedTitle","prdMeta":${details(kind, goal)},"customCheckpoints":[]}""")
        edited <- mentor.request(PATCH, path, patch)
        _ = assertEquals(edited.field[Json]("meta").field[String]("title"), updatedTitle)
        _ = assertEquals(edited.field[Json]("prdMeta").field[String]("projectGoal"), goal)
        _ = assertEquals(edited.field[List[Json]]("customCheckpoints"), Nil)
        _ = assertEquals(edited.field[Json]("repository"), card.field[Json]("repository"))
        managed <- mentor.request(GET, "/me/projects/managed")
        _ = assertEquals(managed.field[List[Json]]("hits").map(_.field[String]("id")), List(id))
        _ <- mentor.noContent(DELETE, path)
        _ <- guest.error(GET, path, UnprocessableContent, "PROJECT_NOT_FOUND")
      yield ()

  scenario("moderation requires a comment on rework, supports resubmission and restricts editing after approval"): backend =>
    import backend.*
    import ProjectData.*
    val reason = json("""{"comment":"  Уточните цель  "}""")
    for
      id <- create(backend)
      path = s"/projects/$id"
      _ <- moderator.error(POST, s"$path/status/NeedsRework", BadRequest, "COMMENT_REQUIRED", Json.obj())
      _ <- moderator.error(POST, s"$path/status/Recruiting", BadRequest, "COMMENT_NOT_REQUIRED", reason)
      _ <- moderator.noContent(POST, s"$path/status/NeedsRework", reason)
      _ <- student.error(GET, s"$path/review", Forbidden, "INSUFFICIENT_PERMISSIONS")
      feedback <- mentor.request(GET, s"$path/review")
      _ = assertEquals(feedback.field[String]("comment"), "Уточните цель")
      _ <- mentor.noContent(POST, s"$path/status/Pending", Json.obj())
      _ <- moderator.noContent(POST, s"$path/status/Recruiting", Json.obj())
      _ <- admin.noContent(PATCH, s"$path/promoted", json("""{"isPromoted":true}"""))
      card <- guest.request(GET, path)
      _ = assert(card.field[Boolean]("isPromoted"))
      _ = assertEquals(card.field[String]("status"), "Recruiting")
      _ <- mentor.error(PATCH, path, Forbidden, "FORBIDDEN_EDIT_FIELD", json("""{"type":"Study","roles":[]}"""))
      _ <- admin.noContent(POST, s"$path/status/NotImplemented", Json.obj())
      _ <- mentor.error(PATCH, path, BadRequest, "INVALID_PROJECT_STATUS", json(s"""{"type":"Study","title":"$updatedTitle"}"""))
    yield ()

  scenario("approval fills the last place, closes all competing applications and updates both dashboards"): backend =>
    import backend.*
    import ProjectData.*
    val applications = "/applications"
    for
      (id, role) <- recruit(backend)
      path = s"/projects/$id"
      first <- student.create(applications, applyFor(role), "applicationId")
      second <- secondStudent.create(applications, applyFor(role), "applicationId")
      byOwner <- mentor.request(GET, s"$applications?mode=AsOwner&offset=0&limit=1&projectId=$id&status=Pending&type=Application")
      _ = assertEquals(byOwner.field[Int]("total"), 2)
      _ = assertEquals(byOwner.field[List[Json]]("applications").size, 1)
      applied <- student.request(GET, "/me/projects/applied")
      _ = assertEquals(applied.field[List[Json]]("hits").map(_.field[String]("id")), List(id))
      card <- student.request(GET, path)
      _ = assert(card.field[List[Json]]("roles").head.field[Boolean]("isAppliedByMe"))
      _ <- mentor.noContent(POST, s"$applications/$first/status/Approved")
      closed <- secondStudent.request(GET, s"$applications?mode=AsStudent&offset=0&limit=10&status=Closed")
      _ = assertEquals(closed.field[List[Json]]("applications").map(_.field[String]("applicationID")), List(second))
      team <- guest.request(GET, s"$path/team")
      _ = assertEquals(team.asArray.map(_.toList.map(_.field[Int]("userId"))), Some(List(2)))
      joined <- student.request(GET, "/me/projects/participating")
      _ = assertEquals(joined.field[List[Json]]("hits").map(_.field[String]("id")), List(id))
      _ <- mentor.error(DELETE, s"$path/team/2", Forbidden, "ACCESS_DENIED")
      _ <- admin.noContent(DELETE, s"$path/team/2")
      _ <- assertIO(guest.request(GET, s"$path/team"), Json.arr())
      _ <- admin.error(DELETE, s"$path/team/2", UnprocessableContent, "TEAM_MEMBER_NOT_FOUND")
    yield ()

  scenario("likes are private and removing a like removes the project from the student's list"): backend =>
    import backend.*
    for
      (id, _) <- ProjectData.recruit(backend)
      path = s"/projects/$id"
      _ <- student.noContent(POST, s"$path/like")
      own <- student.request(GET, path)
      other <- secondStudent.request(GET, path)
      _ = assert(own.field[Boolean]("isLikedByMe"))
      _ = assert(!other.field[Boolean]("isLikedByMe"))
      liked <- student.request(GET, "/me/projects/liked")
      _ = assertEquals(liked.field[List[Json]]("hits").map(_.field[String]("id")), List(id))
      _ <- student.noContent(DELETE, s"$path/like")
      empty <- student.request(GET, "/me/projects/liked")
      _ = assertEquals(empty.field[Int]("total"), 0)
      _ <- guest.error(GET, "/projects?status=Pending", Forbidden, "INSUFFICIENT_PERMISSIONS")
      publicResults <- guest.request(GET, "/projects?status=Recruiting&status=InProgress&limit=4&offset=1")
    yield
      assertEquals(publicResults.field[Int]("limit"), 4)
      assertEquals(publicResults.field[Int]("offset"), 1)
      assertEquals(publicResults.field[List[Json]]("hits"), Nil)

  scenario("an active project's latest patch stays private until review and cannot be approved twice"): backend =>
    import backend.*
    import ProjectData.*
    val patch = json(s"""{"type":"Study","title":"$updatedTitle"}""")
    val approve = json("""{"verdict":"Approved"}""")
    for
      (id, _) <- recruit(backend)
      path = s"/projects/$id"
      _ <- mentor.request(PATCH, path, json(s"""{"type":"Study","description":"$description"}"""))
      unchanged <- mentor.request(PATCH, path, patch)
      _ = assertEquals(unchanged.field[Json]("meta").field[String]("title"), originalTitle)
      _ = assert(unchanged.field[Boolean]("hasPendingProposal"))
      _ <- student.error(GET, s"$path/proposal", Forbidden, "ACCESS_DENIED")
      pending <- moderator.request(GET, "/projects/proposals")
      _ = assertEquals(pending.field[Int]("total"), 1)
      proposal <- mentor.request(GET, s"$path/my-proposal")
      _ = assertEquals(proposal.field[Json]("patch").field[String]("title"), updatedTitle)
      _ <- assertIO(moderator.request(GET, s"$path/proposal"), proposal)
      review = s"/projects/proposals/${proposal.field[String]("id")}/review"
      _ <- moderator.error(POST, review, BadRequest, "COMMENT_REQUIRED", json("""{"verdict":"Rejected"}"""))
      _ <- moderator.error(POST, review, BadRequest, "INVALID_VERDICT", json("""{"verdict":"Pending"}"""))
      _ <- moderator.noContent(POST, review, approve)
      _ <- moderator.error(POST, review, BadRequest, "INVALID_PROPOSAL_STATUS", approve)
      published <- guest.request(GET, path)
      _ = assertEquals(published.field[Json]("meta").field[String]("title"), updatedTitle)
      _ <- mentor.error(GET, s"$path/my-proposal", UnprocessableContent, "PROPOSAL_NOT_FOUND")
    yield ()

  scenario("the author can withdraw an edit and a rejected proposal leaves the published project intact"): backend =>
    import backend.*
    import ProjectData.*
    val patch = json(s"""{"type":"Study","title":"$updatedTitle"}""")
    for
      (id, _) <- recruit(backend)
      path = s"/projects/$id"
      _ <- mentor.request(PATCH, path, patch)
      _ <- student.error(DELETE, s"$path/proposal", Forbidden, "ACCESS_DENIED")
      _ <- mentor.noContent(DELETE, s"$path/my-proposal")
      _ <- mentor.error(DELETE, s"$path/proposal", UnprocessableContent, "PROPOSAL_NOT_FOUND")
      _ <- mentor.request(PATCH, path, patch)
      proposal <- mentor.request(GET, s"$path/proposal")
      review = s"/projects/proposals/${proposal.field[String]("id")}/review"
      _ <- moderator.noContent(POST, review, json("""{"verdict":"Rejected","comment":"Уточните название"}"""))
      after <- mentor.request(GET, path)
    yield
      assertEquals(after.field[Json]("meta").field[String]("title"), originalTitle)
      assertEquals(after.field[Option[Boolean]]("hasPendingProposal"), Some(false))

  scenario("hour submissions credit only increases, reject a mixed decrease atomically and retain an audit trail"): backend =>
    import backend.*
    import ProjectData.*
    def batch(first: Int, second: Int) = json(s"""{"records":[
      {"studentId":2,"weekNumber":1,"hours":$first},{"studentId":2,"weekNumber":2,"hours":$second}
    ]}""")
    def ledger = sql"""SELECT week_number, amount FROM score_transactions
                       WHERE student_id = 2 AND is_credit AND tx_type = 'EarnedFromSprint'
                       ORDER BY week_number, amount""".query[(Int, Int)].to[List].transact(xa)
    for
      (id, role) <- recruit(backend)
      application <- student.create("/applications", applyFor(role), "applicationId")
      _ <- mentor.noContent(POST, s"/applications/$application/status/Approved")
      sprints <- guest.request(GET, s"/projects/$id/sprints")
      _ = assertEquals(sprints.asArray.map(_.toList.map(_.field[String]("id"))), Some(List("202402_S1", "202402_S2")))
      _ <- assertIO(guest.request(GET, "/sprints?year=2024&month=2"), sprints)
      _ <- guest.error(GET, "/sprints?month=13", BadRequest, "INVALID_MONTH")
      sprint = s"/projects/$id/sprints/202402_S1"
      path = s"$sprint/hours"
      _ <- mentor.error(POST, path, Forbidden, "SPRINT_CLOSED", batch(40, 17))
      _ <- admin.noContent(POST, s"/admin/projects/$id/unblock")
      _ <- student.error(POST, path, Forbidden, "FORBIDDEN", batch(40, 17))
      _ <- mentor.error(POST, path, BadRequest, "INVALID_REQUEST", batch(41, 17))
      _ <- mentor.noContent(POST, path, batch(40, 17))
      _ <- mentor.noContent(POST, path, batch(40, 17))
      _ <- assertIO(ledger, List((1, 40), (2, 17)))
      _ <- mentor.error(POST, path, BadRequest, "HOURS_DECREASE_NOT_SUPPORTED", batch(39, 18))
      _ <- assertIO(ledger, List((1, 40), (2, 17)))
      _ <- mentor.noContent(POST, path, batch(40, 25))
      _ <- assertIO(ledger, List((1, 40), (2, 8), (2, 17)))
      balance <- sql"SELECT current_discipline_score, store_currency FROM student_score_balances WHERE student_id = 2".query[(Int, Int)].unique.transact(xa)
      _ = assertEquals(balance, (60, 5))
      _ <- assertIO(student.request(GET, "/users/me/scores"), json("""{"userId":2,"totalScore":65}"""))
      status <- student.request(GET, s"$sprint/grading-status")
      _ = assertEquals(status.field[String]("overallState"), "Closed")
      summary <- mentor.request(GET, s"/projects/$id/timesheet/summary")
      row = summary.field[List[Json]]("students").head
    yield
      assertEquals(row.field[Int]("totalHours"), 65)
      assertEquals(row.field[List[Json]]("sprints").map(_.field[Json]("hoursByWeeks")), List(json("[40,25]"), json("[null,null]")))

  scenario("concurrent duplicate grading credits once, zero satisfies a missing week and overrides expire on the boundary"): backend =>
    import backend.*
    import cats.syntax.all.*
    import ru.tpu.project.core.Fixtures.{first, hours, second}
    import ru.tpu.project.core.domain.project.ProjectId
    import ru.tpu.project.core.domain.project.sprint.{ProjectOverride, WeekNumber}
    import ru.tpu.project.core.domain.project.sprint.dto.StudentHoursInput
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.infra.repository.{ProjectOverrideDoobie, SprintStudentHoursDoobie}
    val records = SprintStudentHoursDoobie.impl(xa)
    val overrides = ProjectOverrideDoobie.impl(xa)
    val now = java.time.Instant.parse("2024-02-15T00:00:00Z")
    val until = now.plus(java.time.Duration.ofDays(14))
    val member = UserId(2)
    val firstWeek = StudentHoursInput(member, WeekNumber.First, hours(8))
    val zero = StudentHoursInput(member, WeekNumber.Second, hours(0))
    def debt(project: ProjectId) = records.hasUngradedPastSprints(project, first.startDate, second.endDate, List(member), second.startDate).value
    for
      (id, role) <- ProjectData.recruit(backend)
      project = ProjectId.unsafe(id)
      _ <- guest.request(GET, s"/projects/$id/sprints")
      _ <- sql"INSERT INTO project_role_places (role_id, user_id, joined_at) VALUES ($role, 2, '2024-02-15 12:00:00+00')".update.run.transact(xa)
      _ <- assertIO(debt(project), Right(false))
      _ <- sql"UPDATE project_role_places SET joined_at='2024-02-14 12:00:00+00' WHERE user_id = 2".update.run.transact(xa)
      _ <- assertIO(debt(project), Right(true))
      batch = List(firstWeek.copy(hours = hours(3)), firstWeek)
      submit = records.submitHoursBatch(first.sprintId, project, batch, now).value
      applied <- (submit, submit).parTupled
      _ = assert(applied._1.isRight && applied._2.isRight)
      _ <- assertIO(debt(project), Right(true))
      _ <- records.submitHoursBatch(first.sprintId, project, List(zero), now).value.rethrow
      _ <- assertIO(debt(project), Right(false))
      credits <- sql"SELECT amount FROM score_transactions WHERE student_id = 2".query[Int].to[List].transact(xa)
      _ = assertEquals(credits, List(8))
      _ <- overrides.saveOverride(ProjectOverride(project, until, UserId(1), now)).value.rethrow
      _ <- assertIO(overrides.isOverrideActive(project, until.minusMillis(1)).value, Right(true))
      _ <- assertIO(overrides.isOverrideActive(project, until).value, Right(false))
    yield ()

  scenario("vector refresh indexes each project type and user exactly once until their data changes"): backend =>
    import backend.*
    import cats.data.EitherT
    import cats.effect.Ref
    import cats.syntax.all.*
    import ru.tpu.project.core.algebra.client.embedding.EmbeddingClient
    import ru.tpu.project.core.domain.error.ClientError
    import ru.tpu.project.core.domain.project.ProjectId
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.core.job.UpdateVectorsJob
    import TestApi.given
    for
      input <- ProjectData.payload(backend)
      ids <- List("Study", "Case", "Real").traverse: kind =>
        val data = input.mapObject(_.add("type", Json.fromString(kind)).add("prdMeta", ProjectData.details(kind, ProjectData.description)))
        mentor.create("/projects", data, "projectId").map(ProjectId.unsafe)
      calls <- Ref.of[IO, List[List[String]]](Nil)
      embeddings = new EmbeddingClient[IO]:
        def embed(texts: List[String]): EitherT[IO, ClientError, List[Array[Double]]] =
          EitherT.liftF(calls.update(_ :+ texts).as(texts.indices.map(i => Array.fill(312)(i.toDouble)).toList))
      refresh = UpdateVectorsJob.run(modules.projectRepo, modules.userRepo, embeddings, modules.projectSearchClient)
      _ <- refresh
      _ <- refresh
      seen <- calls.get
      _ = assertEquals(seen.map(_.size), List(6, 10))
      _ = assertEquals(seen.head.grouped(2).map(_.head).toList, List.fill(3)("Scala"))
      _ = assert(seen.head.exists(_.contains("Видение продукта")))
      _ = assert(seen.head.exists(_.contains("Задача:")))
      _ = assert(seen.head.exists(_.contains("Функциональность:")))
      _ = assert(seen.last.exists(_.contains("Иван Студент")))
      stored <- modules.projectRepo.findVectors(ids).value.rethrow
      _ = assertEquals(stored.map(_.projectId).toSet, ids.toSet)
      _ = assertEquals(stored.map(_.tagsVector.map(_.length)).distinct, List(Some(312)))
      _ = assertEquals(stored.flatMap(_.textVector.map(_.head)).sorted, List(1d, 3d, 5d))
      _ <- assertIO(modules.userRepo.findOutdatedIds(20).value, Right(Nil))
      _ <- student.request(PATCH, "/users/me", json("""{"bio":"Новая специальность"}"""))
      _ <- assertIO(modules.userRepo.findOutdatedIds(20).value, Right(List(UserId(2))))
      _ <- refresh
      updated <- calls.get
      _ = assertEquals(updated.last.length, 2)
      _ = assert(updated.last.last.contains("Новая специальность"))
      vector <- modules.userRepo.findVectors(List(UserId(2))).value.rethrow
      _ = assertEquals(vector.head.textVector.map(_.length), Some(312))
      _ <- student.request(GET, "/projects?sort=relevance")
      _ <- guest.request(GET, "/projects?sort=relevance")
      queries <- searches.get
    yield
      assertEquals(queries.head.field[List[Double]]("vector"), List.fill(312)(0.5d))
      assertEquals(queries.head.field[Json]("hybrid").field[String]("embedder"), "default")
      assertEquals(queries.last.field[Option[List[Double]]]("vector"), None)

  scenario("a title-only edit requires the project type discriminator on the wire"): backend =>
    import backend.*
    import ProjectData.*
    val title = json(s"""{"title":"$updatedTitle"}""")
    for
      id <- create(backend)
      path = s"/projects/$id"
      _ <- mentor.error(PATCH, path, BadRequest, "INVALID_REQUEST", title)
      original <- mentor.request(GET, path)
      _ = assertEquals(original.field[Json]("meta").field[String]("title"), originalTitle)
      changed <- mentor.request(PATCH, path, title.deepMerge(json("""{"type":"Study"}""")))
    yield assertEquals(changed.field[Json]("meta").field[String]("title"), updatedTitle)

  scenario("the calendar job reads ordered deadlines, advances one stage per run and skips completed projects"): backend =>
    import backend.*
    import TestApi.given
    import ru.tpu.project.core.job.AdvanceProjectStatusJob
    def advance = AdvanceProjectStatusJob.run(modules.projectRepo)
    for
      _ <- advance
      (id, _) <- ProjectData.recruit(backend)
      ids <- modules.projectRepo.findAllIds().value
      _ = assertEquals(ids.map(_.map(_.value)), Right(List(id)))
      getStatus = guest.request(GET, s"/projects/$id").map(_.field[String]("status"))
      _ <- advance *> assertIO(getStatus, "RecruitmentCompleted")
      _ <- advance *> assertIO(getStatus, "InProgress")
      _ <- advance *> assertIO(getStatus, "Completed")
      _ <- advance *> assertIO(getStatus, "Completed")
    yield ()

  scenario("a failed foreign key check rolls back changes to a project and all its tags"): backend =>
    import backend.*
    import ProjectData.*
    val invalid = json(s"""{"type":"Study","title":"$updatedTitle","tagIds":["MissingTag000001"]}""")
    for
      id <- create(backend)
      path = s"/projects/$id"
      _ <- admin.noContent(PUT, "/users/3/roles/Moderator", Json.obj())
      before <- mentor.request(GET, path)
      _ <- mentor.error(PATCH, path, UnprocessableContent, "NOT_FOUND", invalid)
      after <- mentor.request(GET, path)
    yield assertEquals(after, before)

  scenario("role removals and capacity changes protect existing participants"): backend =>
    import backend.*
    import ProjectData.*
    for
      (id, role) <- recruit(backend)
      path = s"/projects/$id"
      _ <- admin.noContent(PUT, "/users/3/roles/Moderator", Json.obj())
      appId <- student.create("/applications", applyFor(role), "applicationId")
      _ <- mentor.noContent(POST, s"/applications/$appId/status/Approved")
      card <- mentor.request(GET, path)
      roleType = card.field[List[Json]]("roles").head.field[Json]("roleType").field[String]("id")
      remove = json(s"""{"type":"Study","roleIdsToDelete":["$role"]}""")
      resize = json(s"""{"type":"Study","roles":[{"roleId":"$role","roleTypeId":"$roleType","placesCount":0,"minPlacesCount":0}]}""")
      _ <- mentor.error(PATCH, path, BadRequest, "ROLES_OCCUPIED", remove)
      _ <- mentor.error(PATCH, path, BadRequest, "PLACES_OCCUPIED", resize)
      _ <- mentor.error(PATCH, path, BadRequest, "UNKNOWN_ROLE_IDS", json("""{"type":"Study","roleIdsToDelete":["MissingRole00001"]}"""))
      after <- mentor.request(GET, path)
    yield assertEquals(after, card)

  List("Study", "Case", "Real").foreach: kind =>
    scenario(s"$kind updates reconcile roles, tags and resources directly and after moderation"): backend =>
      import backend.*
      import ProjectData.*
      val goal = "Обновлённое описание цели, задач и метрик проекта. " * 3

      def change(card: Json, remove: String, tag: String, size: Int, url: String): Json =
        val role = card.field[List[Json]]("roles").find(_.field[String]("roleId") != remove).getOrElse(fail(s"No remaining role in $card"))
        val roleId = role.field[String]("roleId")
        val roleType = role.field[Json]("roleType").field[String]("id")
        val repo = card.field[List[Json]]("repository").head.deepMerge(Json.obj("url" -> Json.fromString(url)))
        json(s"""{
          "type":"$kind","tagIds":["$tag"],"roleIdsToDelete":["$remove"],
          "roles":[
            {"roleId":"$roleId","roleTypeId":"$roleType","placesCount":$size,"minPlacesCount":1},
            {"roleTypeId":"$roleType","placesCount":1,"minPlacesCount":0}
          ],
          "repository":[$repo], "prdMeta":${details(kind, goal)},
          "customCheckpoints":[{"title":"Встреча $size","deadline":"2024-02-13"}]
        }""")

      def verify(card: Json, removed: String, patch: Json, size: Int): Unit =
        val roles = card.field[List[Json]]("roles")
        assertEquals(roles.map(_.field[Int]("placesCount")).sorted, List(1, size))
        assert(!roles.exists(_.field[String]("roleId") == removed))
        assertEquals(card.field[List[Json]]("tags").map(_.field[String]("tagId")), patch.field[List[String]]("tagIds"))
        assertEquals(card.field[Json]("repository"), patch.field[Json]("repository"))
        assertEquals(card.field[Json]("customCheckpoints"), patch.field[Json]("customCheckpoints"))
        assertEquals(card.field[Json]("prdMeta").field[String]("projectGoal"), goal)

      for
        _ <- admin.noContent(PUT, "/users/3/roles/Moderator", Json.obj())
        input <- payload(backend, kind)
        role = input.field[List[Json]]("roles").head
        secondRole = role.deepMerge(json("""{"placesCount":4}"""))
        id <- mentor.create("/projects", input.deepMerge(Json.obj("roles" -> Json.arr(role, secondRole))), "projectId")
        path = s"/projects/$id"
        card <- mentor.request(GET, path)
        oldTag = input.field[List[String]]("tagIds").head
        group = card.field[Json]("primaryTag").field[String]("groupId")
        tag <- admin.create("/tags", json(s"""{"tagName":"Навигация","groupId":"$group"}"""), "tagId")
        deleted = card.field[List[Json]]("roles").head.field[String]("roleId")
        first = change(card, deleted, tag, 2, "https://example.org/repo2")
        edited <- mentor.request(PATCH, path, first)
        _ = verify(edited, deleted, first, 2)
        _ <- moderator.noContent(POST, s"$path/status/Recruiting", Json.obj())
        obsolete = edited.field[List[Json]]("roles").find(_.field[Int]("placesCount") == 1).getOrElse(fail("No new role")).field[String]("roleId")
        second = change(edited, obsolete, oldTag, 3, "https://example.org/repo3")
        pending <- mentor.request(PATCH, path, second)
        _ = assertEquals(pending.field[Json]("repository"), first.field[Json]("repository"))
        proposal <- moderator.request(GET, s"$path/proposal")
        review = s"/projects/proposals/${proposal.field[String]("id")}/review"
        _ <- moderator.noContent(POST, review, json("""{"verdict":"Approved"}"""))
        published <- guest.request(GET, path)
        _ = verify(published, obsolete, second, 3)
      yield assertEquals(published.field[Json]("taskTracker"), input.field[Json]("taskTracker"))

  scenario("invalid role skills and platform categories are rejected before creating a project"): backend =>
    import backend.*
    for
      input <- ProjectData.payload(backend)
      other <- admin.create("/role-types", json("""{"name":"Аналитик"}"""), "roleTypeId")
      role = input.field[List[Json]]("roles").head.deepMerge(Json.obj("roleTypeId" -> Json.fromString(other)))
      repo = input.field[List[Json]]("repository").head
      _ <- mentor.error(POST, "/projects", BadRequest, "SKILL_ROLE_MISMATCH", input.deepMerge(Json.obj("roles" -> Json.arr(role))))
      _ <- mentor.error(POST, "/projects", BadRequest, "DUPLICATE_PLATFORM", input.deepMerge(Json.obj("repository" -> Json.arr(repo, repo))))
      _ <- mentor.error(POST, "/projects", BadRequest, "INVALID_PLATFORM", input.deepMerge(Json.obj("taskTracker" -> Json.arr(repo))))
      _ <- mentor.error(POST, "/projects", BadRequest, "PLATFORM_LINKS_REQUIRED", input.deepMerge(Json.obj("taskTracker" -> Json.arr())))
      managed <- mentor.request(GET, "/me/projects/managed")
    yield assertEquals(managed.field[Int]("total"), 0)

  scenario("project search restricts statuses and skips the external index for an empty application history"): backend =>
    import backend.*
    val restricted = "/projects?status=Pending"
    val applied = "/projects?onlyApplied=true"
    for
      _ <- guest.error(GET, restricted, Forbidden, "INSUFFICIENT_PERMISSIONS")
      _ <- student.error(GET, restricted, Forbidden, "INSUFFICIENT_PERMISSIONS")
      anon <- guest.request(GET, applied)
      _ = assertEquals(anon.field[Int]("total"), 0)
      empty <- student.request(GET, applied)
      _ = assertEquals(empty.field[List[Json]]("hits"), Nil)
      _ <- assertIO(searches.get, List.empty[Json])
      _ <- moderator.request(GET, restricted)
      _ <- guest.request(GET, "/projects?limit=10&offset=2&sort=created_asc")
      queries <- searches.get
    yield
      assertEquals(queries.size, 2)
      assertEquals(queries.head.field[String]("filter"), """status IN ["Pending"]""")
      val public = queries.last.field[String]("filter")
      assert(public.contains("Recruiting") && public.contains("Completed") && !public.contains("Pending"))
      assertEquals(queries.last.field[Int]("limit"), 10)
      assertEquals(queries.last.field[Int]("offset"), 2)
      assertEquals(queries.last.field[List[String]]("sort"), List("createdAt:asc"))

  scenario("relevance search uses applicant IDs and decorates the results with personal skills and likes"): backend =>
    import backend.*
    import ProjectData.*
    for
      (id, role) <- recruit(backend)
      card <- student.request(GET, s"/projects/$id")
      target = card.field[List[Json]]("roles").head
      roleType = target.field[Json]("roleType").field[String]("id")
      skill = target.field[List[Json]]("skills").head.field[String]("skillId")
      profile = json(s"""{"skills":[{"roleTypeId":"$roleType","skillIds":["$skill"]}]}""")
      _ <- student.request(PATCH, "/users/me", profile)
      _ <- student.create("/applications", applyFor(role), "applicationId")
      _ <- student.noContent(POST, s"/projects/$id/like")
      _ <- searchHits.set(List(id))
      result <- student.request(GET, "/projects?onlyApplied=true&sort=relevance")
      query <- searches.get.map(_.head)
      _ = assert(query.field[String]("filter").contains(s"""id IN ["$id"]"""))
      hit = result.field[List[Json]]("hits").head
      _ = assert(hit.field[Boolean]("isLikedByMe"))
      _ = assertEquals(hit.field[List[Json]]("roles").head.field[Double]("relevance"), 1d)
      other <- secondStudent.request(GET, "/projects?sort=relevance")
      otherHit = other.field[List[Json]]("hits").head
      _ <- assertIO(sql"DELETE FROM project_role_skills WHERE role_id = $role".update.run.transact(xa), 1)
      noSkills <- student.request(GET, "/projects?sort=relevance")
      unscored = noSkills.field[List[Json]]("hits").head.field[List[Json]]("roles").head
      _ = assertEquals(unscored.field[Double]("relevance"), 0d)
    yield
      assert(!otherHit.field[Boolean]("isLikedByMe"))
      assertEquals(otherHit.field[List[Json]]("roles").head.field[Double]("relevance"), 0d)

  scenario("role assignment survives pagination and explicit capability exclusions take precedence"): backend =>
    import backend.*
    import cats.syntax.all.*
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.core.domain.user.roles.UserCapability
    val manual = List("Teacher", "Curator", "Roop", "Mentor")
    val id = UserId(2)
    val create = UserCapability.CanCreateProjects
    def canCreate = student.request(GET, "/users/me").map(_.field[List[String]]("capabilities").contains(create.toString))
    for
      _ <- manual.traverse_(name => admin.noContent(PUT, s"/users/2/roles/$name", Json.obj()))
      page <- guest.request(GET, "/users?offset=1&limit=2")
      _ = assertEquals(page.field[Int]("total"), 5)
      users = page.field[List[Json]]("users")
      _ = assertEquals(users.map(_.field[Int]("userId")), List(2, 3))
      _ = assert(manual.forall(users.head.field[List[String]]("roles").contains))
      _ <- assertIO(canCreate, true)
      _ <- assertIO(modules.userRepo.updateExcludedCapabilities(id, Set(create)).value, Right(1))
      _ <- assertIO(canCreate, false)
      _ <- assertIO(modules.userRepo.updateExcludedCapabilities(id, Set.empty).value, Right(1))
      _ <- assertIO(canCreate, true)
      _ <- manual.traverse_(name => admin.noContent(DELETE, s"/users/2/roles/$name"))
      _ <- assertIO(canCreate, false)
    yield ()

  List(PUT, DELETE).foreach: method =>
    scenario(s"checkpoint $method is restricted to users with editing permission"): backend =>
      import backend.*
      val body = if method == PUT then ProjectData.checkpoints else Json.Null
      for
        id <- admin.create("/projects/checkpoints", ProjectData.checkpoints, "checkpointId")
        path = s"/projects/checkpoints/$id"
        _ <- student.error(method, path, Forbidden, "INSUFFICIENT_PERMISSIONS", body)
        _ <- guest.error(method, path, Forbidden, "AUTHORIZATION_FAILED", body)
        changed <- admin.request(method, path, body)
      yield assertEquals(changed.asNumber.flatMap(_.toInt), Some(1))

  // This handler is not mounted by Routes.make. Exercise the isolated handler and its real repository.
  scenario("the standalone settings service persists moderation mode changes by an admin only"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.settings.ModerationMode
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.core.service.settings.SettingsService
    import ru.tpu.project.http.routes.settings.SettingsRoutes
    import ru.tpu.project.infra.repository.SettingsDoobie
    val repo = SettingsDoobie.impl(xa)
    val service = SettingsService.impl(repo, modules.userRepo)
    val routes = SettingsRoutes.routes(service, modules.tokensBuilder).orNotFound
    val editor = new ClientAs(Some(UserId(1)), routes)
    val path = "/admin/settings/moderation-mode"
    for
      initial <- editor.request(GET, path)
      _ = assertEquals(initial.field[String]("mode"), "KPP")
      denied <- service.setModerationMode(UserId(2), ModerationMode.Inspection).value
      _ = assertEquals(denied.left.map(_.code), Left("INSUFFICIENT_CAPABILITY"))
      _ <- editor.error(PUT, path, BadRequest, "INVALID_REQUEST", json("""{"mode":"unknown"}"""))
      _ <- assertIO(editor.request(GET, path), initial)
      _ <- editor.noContent(PUT, path, json("""{"mode":"inspection"}"""))
      _ <- assertIO(repo.getModerationMode.value, Right(ModerationMode.Inspection))
      _ <- editor.noContent(PUT, path, initial)
      _ <- assertIO(editor.request(GET, path), initial)
    yield ()

  scenario("a login with a missing or mismatched local identity cannot create a session or change the profile"): backend =>
    import backend.*
    def login(code: String) = guest.error(
      POST, "/auth/login", Conflict, "LOCAL_ACCOUNT_MISMATCH",
      json(s"""{"code":"$code","codeVerifier":"test"}""")
    )
    for
      before <- guest.request(GET, "/users/5")
      _ <- login("local-teacher")
      _ <- login("local-user")
      _ <- assertIO(guest.request(GET, "/users/5"), before)
      _ <- guest.error(GET, "/users/7", UnprocessableContent, "USER_NOT_FOUND")
      _ <- assertIO(sql"SELECT count(*) FROM sessions".query[Long].unique.transact(xa), 0L)
    yield ()

  scenario("removing profile editing permission blocks both avatar and text edits before any data is written"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.core.domain.user.roles.UserCapability
    val path = "/users/me"
    for
      _ <- assertIO(modules.userRepo.updateExcludedCapabilities(UserId(2), Set(UserCapability.CanUpdateProfileDescription)).value, Right(1))
      before <- student.request(GET, path)
      _ <- student.error(PATCH, path, Forbidden, "INSUFFICIENT_PERMISSIONS", json("""{"bio":"Тест"}"""))
      _ <- student.error(PUT, s"$path/profilePicture", Forbidden, "INSUFFICIENT_PERMISSIONS", json("""{"profilePicture":"https://example.org/a.png"}"""))
      _ <- assertIO(student.request(GET, path), before)
    yield ()

  scenario("university role synchronisation clears only the removed student's details, schools and capabilities"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.user.UserId
    import ru.tpu.project.core.domain.user.roles.student.Student
    import ru.tpu.project.core.domain.user.roles.mentor.Mentor
    import ru.tpu.project.core.domain.user.roles.UserCapability
    val repo = modules.userRepo
    val id = UserId(2)
    def linkedUsers(table: doobie.Fragment) = (fr"SELECT user_id FROM" ++ table ++ fr"ORDER BY user_id").query[Int].to[List].transact(xa)
    for
      user <- repo.find(id).value.rethrow.map(_.get)
      role = user.roles.collectFirst { case s: Student => s }.get
      _ <- assertIO(repo.deleteRole(role).value, Right(1))
      _ <- assertIO(repo.deleteRole(role).value, Right(0))
      _ <- assertIO(linkedUsers(fr"user_student_details"), List(5))
      _ <- assertIO(linkedUsers(fr"user_roles_schools"), List(5))
      remaining <- repo.find(id).value.rethrow.map(_.get)
      _ = assertEquals(remaining.roles, user.roles - role)
      _ = assert(!remaining.capabilities.contains(UserCapability.CanApplyOnProjectRoles))
      _ <- repo.createOrUpdateRole(role).value.rethrow
      _ <- assertIO(repo.find(id).value, Right(Some(user)))
      _ <- assertIO(repo.deleteRole(id, Student).value, Right(1))
      _ <- assertIO(repo.deleteRole(Mentor(UserId(3))).value, Right(1))
      _ <- assertIO(linkedUsers(fr"user_student_details"), List(5))
    yield ()

  scenario("a session for a removed moderator can neither read nor resolve complaints"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.user.UserId
    val absent = new ClientAs(Some(UserId(999)))
    val queue = "/moderation/complaints"
    for
      id <- student.create("/complaints", json("""{"targetUserId":5,"reason":"Проверьте профиль"}"""), "id")
      _ <- absent.error(GET, queue, UnprocessableContent, "USER_NOT_FOUND")
      _ <- absent.error(PUT, s"$queue/$id", UnprocessableContent, "USER_NOT_FOUND", json("""{"status":"Resolved"}"""))
      page <- moderator.request(GET, queue)
    yield assertEquals(page.field[List[Json]]("items").map(_.field[String]("id")), List(id))

  scenario("likes and unlikes are idempotent and a missing project never creates a dangling like"): backend =>
    import backend.*
    for
      _ <- student.error(POST, "/projects/missing1/like", UnprocessableContent, "PROJECT_NOT_FOUND")
      (id, _) <- ProjectData.recruit(backend)
      path = s"/projects/$id/like"
      _ <- student.noContent(POST, path)
      _ <- student.noContent(POST, path)
      _ <- assertIO(sql"SELECT count(*) FROM project_likes".query[Int].unique.transact(xa), 1)
      _ <- student.noContent(DELETE, path)
      _ <- student.noContent(DELETE, path)
      _ <- assertIO(sql"SELECT count(*) FROM project_likes".query[Int].unique.transact(xa), 0)
    yield ()

  scenario("relevance search can use either available user vector without mixing in another user's data"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.user.UserId
    val path = "/projects?sort=relevance"
    def both = modules.userRepo.updateVectors(UserId(2), Array.fill(312)(0.25d), Array.fill(312)(0.75d)).value.rethrow
    for
      _ <- both
      _ <- sql"UPDATE users SET text_vector = NULL WHERE user_id = 2".update.run.transact(xa)
      _ <- student.request(GET, path)
      _ <- both
      _ <- sql"UPDATE users SET tags_vector = NULL WHERE user_id = 2".update.run.transact(xa)
      _ <- student.request(GET, path)
      _ <- secondStudent.request(GET, path)
      queries <- searches.get
    yield
      assertEquals(queries.map(_.field[Option[List[Double]]]("vector")),
        List(
          Some(List.fill(312)(0.25d)), Some(List.fill(312)(0.75d)), None
        ))

  List(
    (None, Forbidden, "AUTHORIZATION_FAILED"),
    (Some(2), Forbidden, "INSUFFICIENT_CAPABILITY"),
    (Some(999), UnprocessableContent, "USER_NOT_FOUND")
  ).foreach: (actor, status, code) =>
    scenario(s"standalone settings PUT reports $code and leaves the mode unchanged"): backend =>
      import backend.*
      import ru.tpu.project.core.domain.settings.ModerationMode
      import ru.tpu.project.core.domain.user.UserId
      import ru.tpu.project.core.service.settings.SettingsService
      import ru.tpu.project.http.routes.settings.SettingsRoutes
      import ru.tpu.project.infra.repository.SettingsDoobie
      val repo = SettingsDoobie.impl(xa)
      val service = SettingsService.impl(repo, modules.userRepo)
      val routes = SettingsRoutes.routes(service, modules.tokensBuilder).orNotFound
      val client = new ClientAs(actor.map(UserId(_)), routes)
      for
        _ <- client.error(PUT, "/admin/settings/moderation-mode", status, code, json("""{"mode":"inspection"}"""))
        _ <- assertIO(repo.getModerationMode.value, Right(ModerationMode.KPP))
      yield ()

  scenario("adding and removing an optional platform preserves both required project links"): backend =>
    import backend.*
    for
      id <- ProjectData.create(backend)
      path = s"/projects/$id"
      first <- mentor.request(GET, path)
      platform <- admin.create("/platforms", json("""{"name":"Wiki","category":"OtherPlatforms"}"""), "platformId")
      link = json(s"""{"platformId":"$platform","name":"Wiki","url":"https://example.org/wiki"}""")
      added <- mentor.request(PATCH, path, Json.obj("type" -> Json.fromString("Study"), "otherPlatforms" -> Json.arr(link)))
      _ = assertEquals(added.field[List[Json]]("otherPlatforms"), List(link))
      _ <- assertIO(mentor.request(GET, path).map(_.field[List[Json]]("otherPlatforms")), List(link))
      _ <- mentor.request(PATCH, path, json("""{"type":"Study","otherPlatforms":[]}"""))
      after <- mentor.request(GET, path)
    yield
      assertEquals(after.field[List[Json]]("otherPlatforms"), Nil)
      List("repository", "taskTracker").foreach: field =>
        assertEquals(added.field[List[Json]](field), first.field[List[Json]](field))
        assertEquals(after.field[List[Json]](field), first.field[List[Json]](field))
