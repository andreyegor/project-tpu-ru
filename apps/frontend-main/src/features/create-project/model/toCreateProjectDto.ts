import { customerIds, type CreateProjectDto } from '@/entities/project'
import type { CreateProjectFormValues } from './projectValidation'

export function toCreateProjectDto(
  value: CreateProjectFormValues,
  ownerId: number,
  knownTagIds: ReadonlySet<string>,
): CreateProjectDto {
  const primaryTagId = value.primaryTag
  if (!primaryTagId || !knownTagIds.has(primaryTagId)) {
    throw new Error('Выберите актуальный основной тег — сохранённый больше не существует')
  }

  const customer = customerIds(value.partnerId)
  if (!customer) throw new Error('Выберите заказчика')

  const tagIds = [...new Set(value.tags.filter(id => knownTagIds.has(id) && id !== primaryTagId))]
  const dto = {
    ownerId,
    ...customer,
    checkpoints: value.checkpoints,
    customCheckpoints: (value.customCheckpoints ?? []).map(({ title, deadline }) => ({ title, deadline })),
    meta: value.meta,
    primaryTagId,
    tagIds,
    roles: value.roles.map(role => ({
      roleTypeId: role.roleTypeId,
      placesCount: role.placesCount,
      minPlacesCount: role.minPlacesCount,
      skillIds: role.skills.map(skill => skill.id),
    })),
    repository: value.links
      .filter(link => link.category === 'Repository')
      .map(({ platformId, name, link }) => ({ platformId, name, url: link })),
    taskTracker: value.links
      .filter(link => link.category === 'TaskTracker')
      .map(({ platformId, name, link }) => ({ platformId, name, url: link })),
    otherPlatforms: value.links
      .filter(link => link.category === 'OtherPlatforms' || link.category === 'DesignEnvironment')
      .map(({ platformId, name, link }) => ({ platformId, name, url: link })),
  }

  const { type, prdMeta } = value
  switch (type) {
    case 'Study': return { ...dto, type, prdMeta }
    case 'Case': return { ...dto, type, prdMeta }
    case 'Real': return { ...dto, type, prdMeta }
  }
}
