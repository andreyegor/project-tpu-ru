package ru.tpu.project.core.domain.user.roles

import cats.syntax.functor.toFunctorOps
import io.circe.Decoder
import io.circe.Encoder

import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.curator.Curator
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.moderator.Moderator
import ru.tpu.project.core.domain.user.roles.roop.Roop
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.teacher.Teacher

trait Role:
  def userId: UserId

  def typeMeta: RoleObject

object Role:
  given Encoder[Role] = Encoder.instance:
    case student: Student => summon[Encoder[Student]].apply(student)
    case teacher: Teacher => summon[Encoder[Teacher]].apply(teacher)
    case mentor: Mentor => summon[Encoder[Mentor]].apply(mentor)
    case default: Default => summon[Encoder[Default]].apply(default)
    case admin: Admin => summon[Encoder[Admin]].apply(admin)
    case curator: Curator => summon[Encoder[Curator]].apply(curator)
    case moderator: Moderator => summon[Encoder[Moderator]].apply(moderator)
    case roop: Roop => summon[Encoder[Roop]].apply(roop)

  given Decoder[Role] = List(
    summon[Decoder[Student]].widen,
    summon[Decoder[Teacher]].widen,
    summon[Decoder[Mentor]].widen,
    summon[Decoder[Default]].widen,
    summon[Decoder[Admin]].widen,
    summon[Decoder[Curator]].widen,
    summon[Decoder[Moderator]].widen,
    summon[Decoder[Roop]].widen
  ).reduceLeft(_ or _)

  def fromName(name: String): Option[RoleObject] =
    name match
      case Student.name => Some(Student)
      case Teacher.name => Some(Teacher)
      case Mentor.name => Some(Mentor)
      case Default.name => Some(Default)
      case Admin.name => Some(Admin)
      case Curator.name => Some(Curator)
      case Moderator.name => Some(Moderator)
      case Roop.name => Some(Roop)
      case _ => None

trait RoleObject:
  def capabilities: Set[UserCapability]
  def managedAutomatically: Boolean
  def name: String
