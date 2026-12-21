package ru.tpu.project.integration

import cats.effect.IO
import doobie.implicits.*
import io.circe.Json
import org.http4s.Method.*
import org.http4s.Request
import org.http4s.Status.*
import org.http4s.Uri
import org.http4s.circe.*

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.integration.TestApi.*

trait AccessScenarios:
  self: RepositoryScenarios =>

  scenario("a delegated administrator can manage other roles until the grant is revoked"): backend =>
    import backend.*
    val grant = "/users/2/roles/Admin"
    val mentorRole = "/users/5/roles/Mentor"
    def canManage = student.request(GET, "/users/me").map(_.field[List[String]]("capabilities").contains("CanManageRoles"))
    def isMentor = secondStudent.request(GET, "/users/me").map(_.field[List[String]]("capabilities").contains("CanCreateProjects"))
    for
      _ <- assertIO(canManage, false)
      _ <- assertIO(isMentor, false)
      _ <- admin.noContent(PUT, grant, Json.obj())
      _ <- assertIO(canManage, true)
      _ <- student.noContent(PUT, mentorRole, Json.obj())
      _ <- assertIO(isMentor, true)
      _ <- admin.noContent(DELETE, grant)
      _ <- assertIO(canManage, false)
      _ <- student.error(DELETE, mentorRole, BadRequest, "INSUFFICIENT_PERMISSIONS")
      _ <- assertIO(isMentor, true)
      _ <- admin.noContent(DELETE, mentorRole)
      _ <- assertIO(isMentor, false)
    yield ()

  scenario("automatic roles and missing targets cannot be changed even by administrators"): backend =>
    import backend.*
    val target = "/users/999/roles/Mentor"
    for
      before <- student.request(GET, "/users/me")
      _ <- admin.error(PUT, "/users/2/roles/Default", BadRequest, "AUTO_MANAGED", Json.obj())
      _ <- admin.error(DELETE, "/users/2/roles/Default", BadRequest, "AUTO_MANAGED")
      _ <- admin.error(PUT, target, UnprocessableContent, "USER_NOT_FOUND", Json.obj())
      _ <- admin.error(DELETE, target, UnprocessableContent, "USER_NOT_FOUND")
      _ <- assertIO(student.request(GET, "/users/me"), before)
    yield ()

  scenario("a session for a removed account cannot read or recreate a profile"): backend =>
    import backend.*
    val removed = new ClientAs(Some(UserId(999)))
    val path = "/users/me"
    for
      _ <- removed.error(GET, path, UnprocessableContent, "USER_NOT_FOUND")
      _ <- removed.error(PATCH, path, UnprocessableContent, "USER_NOT_FOUND", json("""{"bio":"Тест"}"""))
      _ <- removed.error(PUT, s"$path/profilePicture", UnprocessableContent, "USER_NOT_FOUND", json("""{"profilePicture":null}"""))
      _ <- assertIO(modules.userRepo.find(UserId(999)).value.rethrow, None)
    yield ()

  scenario("a guest cannot write the profile or remove an assigned role"): backend =>
    import backend.*
    val path = "/users/me"
    for
      before <- student.request(GET, path)
      _ <- guest.error(PATCH, path, Forbidden, "AUTHORIZATION_FAILED", json("""{"bio":"Тест"}"""))
      _ <- guest.error(PUT, s"$path/profilePicture", Forbidden, "AUTHORIZATION_FAILED", json("""{"profilePicture":null}"""))
      _ <- guest.error(DELETE, "/users/2/roles/Student", Forbidden, "AUTHORIZATION_FAILED")
      _ <- assertIO(student.request(GET, path), before)
    yield ()

  scenario("catalogue readers cannot create, rewrite or remove skills and role types"): backend =>
    import backend.*
    val roleData = json("""{"name":"Аналитик"}""")
    for
      role <- admin.create("/role-types", roleData, "roleTypeId")
      data = json(s"""{"roleTypeId":"$role","skillName":"SQL"}""")
      id <- admin.create("/skills", data, "skillId")
      path = s"/skills/$id"
      original <- guest.request(GET, path)
      changed = original.deepMerge(json("""{"skillName":"Java"}"""))
      _ <- student.error(POST, "/role-types", Forbidden, "INSUFFICIENT_PERMISSIONS", roleData)
      _ <- student.error(POST, "/skills", Forbidden, "INSUFFICIENT_PERMISSIONS", data)
      _ <- student.error(PUT, path, Forbidden, "INSUFFICIENT_PERMISSIONS", changed)
      _ <- student.error(DELETE, path, Forbidden, "INSUFFICIENT_PERMISSIONS")
      _ <- student.error(DELETE, s"/role-types/$role", Forbidden, "INSUFFICIENT_PERMISSIONS")
      _ <- assertIO(guest.request(GET, path), original)
    yield ()

  scenario("invalid partner identifiers, missing partners and forbidden partner creation are distinct failures"): backend =>
    import backend.*
    val partner = json("""{"name":"Тест","profilePicture":"https://example.org/logo.png"}""")
    for
      _ <- student.error(POST, "/partners", Forbidden, "INSUFFICIENT_PERMISSIONS", partner)
      _ <- guest.error(GET, "/partners/NO_ID_01", UnprocessableContent, "PARTNER_NOT_FOUND")
      _ <- guest.error(GET, "/partners/short", BadRequest, "INVALID_REQUEST")
      _ <- assertIO(sql"SELECT count(*) FROM project_partners".query[Long].unique.transact(xa), 0L)
    yield ()

  scenario("a malformed status body is rejected before the project can be published"): backend =>
    import backend.*
    for
      id <- ProjectData.create(backend)
      path = s"/projects/$id"
      _ <- moderator.error(POST, s"$path/status/Recruiting", BadRequest, "INVALID_REQUEST", json("""{"comment":7}"""))
      // A literal JSON null is a supplied body, distinct from a request without a body.
      token <- modules.tokensBuilder.buildAccessToken(UserId(4))
      req = Request[IO](POST, Uri.unsafeFromString(s"$path/status/Recruiting")).withEntity(Json.Null)
      response <- app.run(req.addCookie("accessToken", token.value))
      _ = assertEquals(response.status, BadRequest)
      _ <- assertIO(response.as[Json].map(_.field[String]("code")), "INVALID_REQUEST")
      _ <- assertIO(mentor.request(GET, path).map(_.field[String]("status")), "Pending")
    yield ()

  List("NeedsRework", "Rejected").foreach: status =>
    scenario(s"an omitted status body still enforces the comment requirement for $status"): backend =>
      import backend.*
      for
        id <- ProjectData.create(backend)
        path = s"/projects/$id"
        _ <- moderator.error(POST, s"$path/status/$status", BadRequest, "COMMENT_REQUIRED")
        _ <- assertIO(mentor.request(GET, path).map(_.field[String]("status")), "Pending")
      yield ()

  scenario("a project can be published without a request body when no comment is needed"): backend =>
    import backend.*
    for
      id <- ProjectData.create(backend)
      path = s"/projects/$id"
      _ <- moderator.noContent(POST, s"$path/status/Recruiting")
      _ <- assertIO(mentor.request(GET, path).map(_.field[String]("status")), "Recruiting")
    yield ()
