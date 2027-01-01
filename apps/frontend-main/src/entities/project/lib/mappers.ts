import type { ProjectDto, ProjectCardData } from '../model/types'
import { mapStringToDate } from '@/shared/lib/date'

export const mapProjectDtoToEntity = (dto: ProjectDto): ProjectCardData => {
  return {
    id: dto.id,
    type: dto.type || 'Case',

    tags: dto.tags?.map(t => ({ id: t.tagId, name: t.tagName, groupId: t.groupId })) ?? [],
    primaryTag: { id: dto.primaryTag.tagId, name: dto.primaryTag.tagName, groupId: dto.primaryTag.groupId },

    ownerId: dto.ownerId,
    partner: {
      id: dto.partner.projectPartnerId ?? String(dto.partner.userPartnerId ?? ''),
      userPartnerId: dto.partner.userPartnerId,
      name: dto.partner.name,
      profilePicture: dto.partner.profilePicture ?? ''
    },
    status: dto.status,
    meta: {
      title: dto.meta?.title || '',
      description: dto.meta?.description || ''
    },

    checkpoints: {
      id: dto.checkpoints?.id || '',
      title: dto.checkpoints?.name || '',
      checkpoints: [
        ...(dto.checkpoints?.checkpoints || []),
        ...(dto.customCheckpoints || [])
      ]
        .map(c => ({
          title: c.title,
          deadline: mapStringToDate(c.deadline)
        }))
        .sort((a, b) => a.deadline.getTime() - b.deadline.getTime())
    },

    roles: (dto.roles || []).map(r => ({
      roleId: r.roleId,
      roleTypeId: r.roleType?.id,
      placesCount: r.placesCount,
      minPlacesCount: r.minPlacesCount,
      places: r.places?.length || 0,
      // ID занявших место: по ним считается «я в команде». Раньше здесь терялся весь массив.
      placeUserIds: r.places ?? [],
      meta: {
        name: r.roleType?.name || 'Без названия',
        description: r.meta?.description || ''
      },
      skills: r.skills,
      relevance: r.relevance
    })),

    prdMeta: dto.prdMeta,
    isLiked: dto.isLikedByMe ?? false,
    isPromoted: Boolean(dto.isPromoted),
    // TODO: заглушка под отзывы, пока их нет в API
    hasMyReview: (dto as { hasMyReview?: boolean }).hasMyReview ?? false,

    liked: dto.isLikedByMe ?? false,

    repository: dto.repository,
    taskTracker: dto.taskTracker,
    designEnvironment: dto.designEnvironment || dto.otherPlatforms,
    otherPlatforms: dto.otherPlatforms || dto.designEnvironment
  }
}
