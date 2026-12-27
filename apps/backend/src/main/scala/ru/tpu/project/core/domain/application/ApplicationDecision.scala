package ru.tpu.project.core.domain.project.role.application

import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.role.ProjectRoleId

enum ApplicationDecision:
  case Insert, GlobalLimit, ProjectLimit
  case Existing(id: ProjectRoleApplicationId)

object ApplicationDecision:
  def evaluate(
    roleId: ProjectRoleId,
    projectId: ProjectId,
    pending: List[(ProjectRoleId, ProjectId, ProjectRoleApplicationId)]
  ): ApplicationDecision =
    pending.find(_._1 == roleId) match
      case Some((_, _, id)) => Existing(id)
      case None if pending.size >= 5 => GlobalLimit
      case None if pending.count(_._2 == projectId) >= 2 => ProjectLimit
      case None => Insert
