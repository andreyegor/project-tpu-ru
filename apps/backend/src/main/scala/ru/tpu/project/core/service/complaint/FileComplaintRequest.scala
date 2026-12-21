package ru.tpu.project.core.service.complaint

import sttp.tapir.Schema

import ru.tpu.project.core.domain.complaint.Complaint
import ru.tpu.project.core.domain.complaint.ComplaintId
import ru.tpu.project.core.domain.complaint.ComplaintStatus
import ru.tpu.project.core.domain.user.UserId

case class FileComplaintRequest(targetUserId: UserId, reason: String)
case class FileComplaintResponse(id: ComplaintId)
case class ResolveComplaintRequest(status: ComplaintStatus)
case class ComplaintSearchResponse(items: List[Complaint], total: Long, offset: Int, limit: Int)

object FileComplaintRequest:
  given Schema[FileComplaintRequest] = Schema.derived[FileComplaintRequest]

object FileComplaintResponse:
  given Schema[FileComplaintResponse] = Schema.derived[FileComplaintResponse]

object ResolveComplaintRequest:
  given Schema[ResolveComplaintRequest] = Schema.derived[ResolveComplaintRequest]

object ComplaintSearchResponse:
  given Schema[ComplaintSearchResponse] = Schema.derived[ComplaintSearchResponse]
