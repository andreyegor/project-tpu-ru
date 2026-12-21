package ru.tpu.project.integration

import cats.syntax.all.*
import io.circe.Json
import org.http4s.Method.*
import org.http4s.Status.*

import ru.tpu.project.integration.ProjectData.*
import ru.tpu.project.integration.TestApi.*

trait ApplicationScenarios:
  self: RepositoryScenarios =>

  private val endpoint = "/applications"
  private val mine = s"$endpoint?mode=AsStudent&offset=0&limit=10"
  private val received = s"$endpoint?mode=AsOwner&offset=0&limit=10"

  private def ids(page: Json): List[String] =
    page.field[List[Json]]("applications").map(_.field[String]("applicationID"))

  scenario("a missing role, a role outside recruitment and a missing application have distinct errors"): backend =>
    import backend.*
    val missing = "0000000000000000"
    for
      id <- ProjectData.create(backend)
      card <- mentor.request(GET, s"/projects/$id")
      role = card.field[List[Json]]("roles").head.field[String]("roleId")
      _ <- guest.error(POST, endpoint, Forbidden, "AUTHORIZATION_FAILED", applyFor(role))
      _ <- student.error(POST, endpoint, UnprocessableContent, "ROLE_NOT_FOUND", applyFor(missing))
      _ <- student.error(POST, endpoint, BadRequest, "PROJECT_NOT_ACCEPTING", applyFor(role))
      _ <- mentor.error(POST, s"$endpoint/$missing/status/approved", UnprocessableContent, "APPLICATION_NOT_FOUND")
      _ <- assertIO(mentor.request(GET, received).map(ids), Nil)
      _ <- assertIO(student.request(GET, mine).map(ids), Nil)
    yield ()

  List("cancelled", "rejected").foreach: decision =>
    scenario(s"an application can be $decision by the designated actor but never approved afterwards"): backend =>
      import backend.*
      for
        (id, role) <- recruit(backend)
        application <- student.create(endpoint, applyFor(role), "applicationId")
        path = s"$endpoint/$application/status"
        _ <- secondStudent.error(POST, s"$path/cancelled", Forbidden, "ACCESS_DENIED")
        _ <- mentor.error(POST, s"$path/closed", BadRequest, "INVALID_STATUS")
        _ <- assertIO(mentor.request(GET, s"$received&status=pending").map(ids), List(application))
        actor = if decision == "cancelled" then student else mentor
        _ <- actor.noContent(POST, s"$path/$decision")
        _ <- mentor.error(POST, s"$path/approved", BadRequest, "INVALID_APPLICATION_STATUS")
        _ <- assertIO(student.request(GET, s"$mine&status=$decision").map(ids), List(application))
        _ <- assertIO(mentor.request(GET, s"$received&status=pending").map(ids), Nil)
        _ <- assertIO(guest.request(GET, s"/projects/$id/team"), Json.arr())
        next <- secondStudent.create(endpoint, applyFor(role), "applicationId")
        _ <- mentor.noContent(POST, s"$endpoint/$next/status/approved")
        _ <- student.error(POST, endpoint, BadRequest, "ROLE_FULL", applyFor(role))
      yield ()

  List("cancelled", "approved", "rejected").foreach: decision =>
    scenario(s"an invitation can be $decision only by the designated actor"): backend =>
      import backend.*
      for
        // Both profiles have the same eligible course. The owner also has the mentor role.
        _ <- admin.noContent(PUT, "/users/2/roles/Mentor", Json.obj())
        data <- payload(backend)
        (id, role) <- publish(backend)(student, data)
        body = json(s"""{"roleId":"$role","type":"Invitation","studentId":5}""")
        _ <- mentor.error(POST, endpoint, Forbidden, "ACCESS_DENIED", body)
        invitation <- student.create(endpoint, body, "applicationId")
        path = s"$endpoint/$invitation/status"
        _ <- assertIO(secondStudent.request(GET, s"$mine&type=Invitation&projectId=$id").map(ids), List(invitation))
        _ <- assertIO(student.request(GET, s"$mine&type=Invitation").map(ids), Nil)
        _ <- student.error(POST, s"$path/approved", Forbidden, "ACCESS_DENIED")
        _ <- mentor.error(POST, s"$path/cancelled", Forbidden, "ACCESS_DENIED")
        actor = if decision == "cancelled" then student else secondStudent
        _ <- actor.noContent(POST, s"$path/$decision")
        _ <- assertIO(student.request(GET, s"$received&status=$decision&type=Invitation").map(ids), List(invitation))
        _ <- secondStudent.error(POST, s"$path/rejected", BadRequest, "INVALID_APPLICATION_STATUS")
        team <- guest.request(GET, s"/projects/$id/team")
      yield
        val expected = if decision == "approved" then List(5) else Nil
        assertEquals(team.asArray.map(_.toList.map(_.field[Int]("userId"))), Some(expected))

  scenario("five pending applications block the sixth until one is withdrawn, independently for each student"): backend =>
    import backend.*
    for
      data <- payload(backend)
      roles <- List.fill(6)(publish(backend)(mentor, data).map(_._2)).sequence
      active <- roles.take(5).traverse(role => student.create(endpoint, applyFor(role), "applicationId"))
      last = applyFor(roles.last)
      _ <- student.error(POST, endpoint, BadRequest, "TOO_MANY_ACTIVE_APPLICATIONS", last)
      other <- secondStudent.create(endpoint, last, "applicationId")
      _ <- student.noContent(POST, s"$endpoint/${active.head}/status/cancelled")
      replacement <- student.create(endpoint, last, "applicationId")
      current <- student.request(GET, s"$mine&status=Pending")
      _ = assertEquals(current.field[Int]("total"), 5)
      _ = assertEquals(ids(current).toSet, active.tail.toSet + replacement)
      _ <- assertIO(secondStudent.request(GET, s"$mine&status=Pending").map(ids), List(other))
    yield ()

  scenario("approval in one project preserves a pending request in another without granting two memberships"): backend =>
    import backend.*
    for
      data <- payload(backend)
      (first, role) <- publish(backend)(mentor, data)
      (second, otherRole) <- publish(backend)(mentor, data)
      accepted <- student.create(endpoint, applyFor(role), "applicationId")
      waiting <- student.create(endpoint, applyFor(otherRole), "applicationId")
      _ <- mentor.noContent(POST, s"$endpoint/$accepted/status/approved")
      _ <- mentor.error(POST, s"$endpoint/$waiting/status/approved", BadRequest, "ALREADY_IN_PROJECT")
      _ <- assertIO(student.request(GET, s"$mine&projectId=$second&status=Pending").map(ids), List(waiting))
      _ <- assertIO(guest.request(GET, s"/projects/$second/team"), Json.arr())
      _ <- admin.noContent(DELETE, s"/projects/$first/team/2")
      _ <- mentor.noContent(POST, s"$endpoint/$waiting/status/approved")
      _ <- assertIO(guest.request(GET, s"/projects/$first/team"), Json.arr())
      team <- guest.request(GET, s"/projects/$second/team")
    yield assertEquals(team.asArray.map(_.toList.map(_.field[Int]("userId"))), Some(List(2)))
