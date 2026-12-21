package ru.tpu.project.core.service.user

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.curator.Curator
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.moderator.Moderator
import ru.tpu.project.core.domain.user.roles.roop.Roop
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.teacher.Teacher

class UserRolesSpec extends FunSuite:
  private val id = UserId(91)
  private val roles: List[Role] = List(Admin(id), Curator(id), Default(id), Mentor(id), Moderator(id), Roop(id), Teacher(id), studentRole(id, Course.Third))

  roles.foreach: role =>
    test(s"${role.typeMeta.name} retains its type when converted between the profile and the domain"):
      val dto = RoleResponseUpdate.fromRole(role)
      assertEquals(dto.role, role.typeMeta)
      assertEquals(Role.fromName(dto.role.name), Some(role.typeMeta))
      assertEquals(dto.toRole(id), role)
      assertEquals(role.asJson.hcursor.get[UserId]("userId"), Right(id))
      val profile = UserResponse.fromUser(user(id, role)).asJson
      assertEquals(profile.hcursor.downField("roles").get[Json](role.typeMeta.name), Right(dto.asJson))

  test("multiple roles are keyed by name, and student-specific fields retain their types"):
    val profile = UserResponse.fromUser(user(id, roles*))
    assertEquals(profile.roles.keySet, roles.map(_.typeMeta.name).toSet)
    val rawStudent = profile.roles("Student").asJson
    assertEquals(rawStudent.hcursor.get[String]("course"), Right("3"))
    assertEquals(rawStudent.hcursor.get[String]("school"), Right("ИШИТР"))
    assertEquals(rawStudent.as[RoleResponseUpdate.StudentUseCase].map(_.toRole(id)), Right(studentRole(id, Course.Third)))
    val student: Role = studentRole(id, Course.Third)
    assertEquals(student.asJson.as[Role], Right(student))
    assertEquals(student.asJson.as[Student], Right(studentRole(id, Course.Third)))
    assertEquals(Role.fromName("Guest"), None)
