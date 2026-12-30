package ru.tpu.project.core.domain.project.usecase.dto

import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.partner.CustomerRef
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.tag.ProjectTagId

// Все поля Option — только заполненные будут применены в БД.
// None = не трогать соответствующий аспект проекта.
// title и description независимы от prdMeta — обновляются по отдельности.
case class DtoProjectUpdate(
  customer: Option[CustomerRef],
  title: Option[SafeString[35, 100]],
  description: Option[SafeString[100, 500]],
  prdMeta: Option[DtoProjectDetailsUpdate],
  rolesToInsert: Option[List[RoleUpdateData]],
  rolesToUpdate: Option[List[(ProjectRoleId, RoleUpdateData)]],
  roleIdsToDelete: Option[Set[ProjectRoleId]],
  primaryTagId: Option[ProjectTagId],
  tagsToInsert: Option[Set[ProjectTagId]],
  tagsToDelete: Option[Set[ProjectTagId]],
  repository: Option[List[ProjectPlatformLink]],
  taskTracker: Option[List[ProjectPlatformLink]],
  otherPlatforms: Option[List[ProjectPlatformLink]],
  customCheckpoints: Option[List[ProjectCheckpoint]]
)
