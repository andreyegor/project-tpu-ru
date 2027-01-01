import { customerKey } from '@/entities/project'
import { calculateProjectDraftProgress, type ProjectCardData, type ProjectDraftProgress } from '@/entities/project'
import { mapDateToBackendString } from '@/shared/lib/date'
import type { CreateProjectFormValues } from './useProjectWizard'

export const mapProjectToDraftValues = (
  project: ProjectCardData,
): Partial<CreateProjectFormValues> & { currentStep: number; highestStep: number; progress: ProjectDraftProgress } => {
  // DTO проекта заполняет один список из другого, если API вернул только один из них.
  const otherLinks = [...(project.otherPlatforms ?? []), ...(project.designEnvironment ?? [])]
    .filter((link, index, links) =>
      links.findIndex(item => item.platformId === link.platformId && item.url === link.url) === index
    )

  const values = {
    type: project.type,
    partnerId: customerKey(project.partner),
    meta: project.meta,
    roles: project.roles.map(role => ({
      roleTypeId: role.roleTypeId ?? role.roleId,
      placesCount: role.placesCount,
      minPlacesCount: role.minPlacesCount,
      meta: role.meta,
      skills: role.skills.map(skill => ({ id: skill.skillId, skillName: skill.skillName })),
    })),
    primaryTag: project.primaryTag.id,
    tags: project.tags.map(tag => tag.id),
    checkpoints: project.checkpoints.id,
    // Проект приходит со слитым списком (базовая группа + custom), поэтому после
    // слияния каждый пункт встречается дважды. Дубли нарушают уникальность на
    // бэкенде при PATCH — отдаём строго по одному экземпляру.
    customCheckpoints: project.checkpoints.checkpoints
      .map(checkpoint => ({
        title: checkpoint.title,
        deadline: mapDateToBackendString(checkpoint.deadline),
      }))
      .filter((c, index, all) => all.findIndex((x) => x.title === c.title && x.deadline === c.deadline) === index),
    links: [
      ...(project.repository ?? []).map(link => ({ platformId: link.platformId, name: link.name, category: 'Repository', link: link.url })),
      ...(project.taskTracker ?? []).map(link => ({ platformId: link.platformId, name: link.name, category: 'TaskTracker', link: link.url })),
      ...otherLinks.map(link => ({
        platformId: link.platformId,
        name: link.name,
        category: 'OtherPlatforms',
        link: link.url,
      })),
    ],
    prdMeta: project.prdMeta,
    extraFieldsForAll: {
      partnerName: project.partner.name,
      primaryTagName: project.primaryTag.name,
      tags: project.tags.map(tag => tag.name),
    },
  } as unknown as Partial<CreateProjectFormValues>

  return {
    ...values,
    currentStep: 1,
    highestStep: 5,
    progress: calculateProjectDraftProgress(values),
  }
}
