package ru.tpu.project.core.domain.user.roles.student

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*

import ru.tpu.project.core.domain.uniapi.ApiStudentData
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.*

case class Student(
  userId: UserId,
  course: Course,
  school: School,
  meta: StudentMeta
) extends Role:
  override val typeMeta = Student

object Student extends RoleObject:
  override val capabilities: Set[UserCapability] = Set(
    UserCapability.CanApplyOnProjectRoles,
  )
  override val managedAutomatically = true
  override val name = "Student"
  def fromApiStudentData(
    userId: UserId,
    apiStudentData: ApiStudentData
  ): Student =
    Student(
      userId,
      apiStudentData.course,
      apiStudentData.school,
      StudentMeta(
        apiStudentData.group
      )
    )
  given Encoder[Student] = deriveEncoder[Student]
  given Decoder[Student] = deriveDecoder[Student]
