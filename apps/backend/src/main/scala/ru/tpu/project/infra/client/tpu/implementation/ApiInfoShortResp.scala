package ru.tpu.project.infra.client.tpu.implementation

import ru.tpu.project.core.domain.user.roles.student.School

private[tpu] case class ApiInfoShortResp(data: ApiInfoShortDataWrapper)

private[tpu] case class ApiInfoShortDataWrapper(studies: List[ApiInfoShortData])

private[tpu] case class ApiInfoShortData(
  id: Int,
  department: String,
  department_id: Int
):
  lazy val school: Option[School] = department_id match
    case 9171 => Some(School.BS)
    case 9151 => Some(School.PISH)
    case 7950 => Some(School.ISHITR)
    case 7976 => Some(School.ISHNKB)
    case 7870 => Some(School.ISHNPT)
    case 8082 => Some(School.ISPR)
    case 8021 => Some(School.ISHE)
    case 7863 => Some(School.IYATS)
    case 8118 => Some(School.ISHFVP)
    case 8120 => Some(School.ISHKBMT)
    case 9222 => Some(School.SHON)
    case _ => None
