package ru.tpu.project.core.domain.user.roles

import doobie.Meta
import doobie.postgres.implicits.*
import io.circe.Encoder
import sttp.tapir.Schema

enum UserCapability:
  // User
  case CanUpdateEmailByApi
  case CanUpdateFullNameByApi
  case CanUpdateProfileDescription
  // Student
  case CanApplyOnProjectRoles

  // Mentor
  case CanManageOwnProjects
  case CanCreateProjects
  case CanManageOwnProjectsApplications
  case CanGradeOwnSprintHours
  case CanManageOwnProjectTeams
  case CanPendProjects
  case CanViewOwnReviewComment
  case CanNotImplementOwnProject

  // Moderator
  case CanManageUserComplaints

  // Moderator || Admin
  case CanReviewProjects
  case CanViewAnyReviewComment

  // Admin
  case CanManageRoles
  case CanManagePartners
  case CanEditCheckpoints
  case CanEditSkills
  case CanEditTags
  case CanEditPlatforms
  case CanManageProjectRoleTypes
  case CanSearchAnyProjects
  case CanUpdateProjectStatus
  case CanPromoteProject
  case CanManageSystemSettings // Moderation mode, etc.
  case CanGradeSprintHours
  case CanManageAnyProjectTeams
  case CanGradeAnySprintHours
  case CanUnblockProjects
  case CanViewAnyUserScores
  case CanNotImplementAnyProject

object UserCapability:
  given Encoder[UserCapability] = Encoder.encodeString.contramap[UserCapability](_.toString)
  given Schema[UserCapability] = Schema.string

  given Meta[List[UserCapability]] =
    Meta[Array[String]]
      .imap(_.toList.map(UserCapability.valueOf))(
        _.map(_.toString).toArray
      )
