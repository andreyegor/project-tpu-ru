package ru.tpu.project.infra.client.tpu.implementation

import java.time.Instant
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneOffset

import ru.tpu.project.core.domain.user.roles.student.Course

private[tpu] case class ApiInfoStudyResp(data: ApiInfoStudyDataWrapper)

private[tpu] case class ApiInfoStudyDataWrapper(
  studies: List[ApiInfoStudyData]
)

private[tpu] case class ApiInfoStudyData(
  id: Int,
  gruppa: ApiInfoStudyData.Gruppa,
  study: ApiInfoStudyData.Study
):
  lazy val group: String = gruppa.title
  lazy val course: Option[Course] = study.current.course match
    case 1 if study.quantity.course == 2 => Some(Course.FirstMag)
    case 2 if study.quantity.course == 2 => Some(Course.SecondMag)
    case 1 => Some(Course.First)
    case 2 => Some(Course.Second)
    case 3 => Some(Course.Third)
    case 4 => Some(Course.Fourth)
    case 5 => Some(Course.Fifth)
    case 6 => Some(Course.Sixth)
    case _ => None

  def isGraduated(now: Instant): Boolean =
    val graduation = LocalDateTime
      .of(study.years.graduation, Month.AUGUST, 1, 0, 0)
      .toInstant(ZoneOffset.UTC)
    now.isAfter(graduation)

private[tpu] object ApiInfoStudyData:
  case class Gruppa(id: Int, title: String, is_elder: Boolean)
  case class Study(
    current: Study.Current,
    quantity: Study.Quantity,
    years: Study.Years
  )
  object Study:
    case class Current(course: Int, semester: Int)
    case class Quantity(course: Int, semester: Int)
    case class Years(admission: Int, graduation: Int)
