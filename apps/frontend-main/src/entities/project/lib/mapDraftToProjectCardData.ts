import { customerIds } from '../model/customer'
import { mapStringToDate } from '@/shared/lib/date'
import type { ProjectCardData } from '../model/types'
import { PROJECT_FORMATS } from '../model/constants'
import { readProjectDraftValues, type ProjectDraft } from '../model/draft'

export const mapDraftToProjectCardData = (
  draft: ProjectDraft
): ProjectCardData | null => {
  const draftValues = readProjectDraftValues(draft)

  if (!draftValues || Object.keys(draftValues).length === 0) return null

  const checkpoints = Array.isArray(draftValues.customCheckpoints)
    ? draftValues.customCheckpoints
    : Array.isArray(draftValues.checkpoints) ? draftValues.checkpoints : []
  const primaryTagName = draftValues.extraFieldsForAll?.primaryTagName || 'Проект'
  const customer = customerIds(draftValues.partnerId)
  const tags = (draftValues.extraFieldsForAll?.tags || []).map((name, idx) => ({
    id: `draft-tag-${idx}`,
    name,
    groupId: `draft-group-${idx}`,
  }))

  return {
    id: '',
    type: PROJECT_FORMATS.find(format => format === draftValues.type) ?? 'Study',
    tags,
    primaryTag: {
      id: draftValues.primaryTag || 'draft-primary-tag',
      name: primaryTagName,
      groupId: 'draft-group-primary',
    },
    ownerId: 0,
    status: 'Pending',
    isPromoted: false,
    partner: {
      id: customer?.partnerId ?? String(customer?.userPartnerId ?? ''),
      userPartnerId: customer?.userPartnerId,
      name: customer ? draftValues.extraFieldsForAll?.partnerName || '' : '',
      profilePicture: '',
    },
    meta: {
      title: draftValues.meta?.title || 'Черновик проекта',
      description: draftValues.meta?.description || '',
    },
    checkpoints: {
      id: typeof draftValues.checkpoints === 'string' ? draftValues.checkpoints : 'draft-checkpoints',
      title: 'Ключевые точки',
      checkpoints: checkpoints.map(c => ({
        title: c.title,
        deadline: mapStringToDate(c.deadline ?? ''),
      })),
    },
    roles: (draftValues.roles || []).map(r => ({
      roleId: r.roleTypeId || '',
      placesCount: r.placesCount || 0,
      minPlacesCount: r.minPlacesCount || 0,
      places: 0,
      placeUserIds: [],
      meta: {
        name: r.meta?.name || 'Без названия',
        description: r.meta?.description || '',
      },
      skills: (r.skills || []).map(s => ({
        skillId: s.id,
        skillName: s.skillName,
      })),
    })),
    prdMeta: { projectGoal: '', ...draftValues.prdMeta },
    isLiked: false,
    liked: false,
    hasMyReview: false,
  }
}
