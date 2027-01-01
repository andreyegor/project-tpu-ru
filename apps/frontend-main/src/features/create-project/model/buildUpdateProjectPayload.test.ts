import { describe, expect, it } from 'vitest'
import { mapDraftToProjectCardData, type CreateProjectDto, type ProjectCardData } from '@/entities/project'
import { buildUpdateProjectPayload } from './buildUpdateProjectPayload'
import { mapDateToBackendString } from '@/shared/lib/date'

const makeProject = (): ProjectCardData => {
  const base = mapDraftToProjectCardData({ type: 'Study' })!
  return {
    ...base,
    id: 'p-1',
    type: 'Study',
    ownerId: 10,
    partner: { id: 'partner-1', name: 'Партнёр', profilePicture: '' },
    primaryTag: { id: 'tag-primary', name: 'Web', groupId: 'g1' },
    tags: [{ id: 'tag-1', name: 'React', groupId: 'g2' }],
    checkpoints: {
      id: 'cp-1',
      title: 'Семестр',
      checkpoints: [{ title: 'Старт', deadline: new Date(2026, 8, 1) }],
    },
    roles: [
      {
        roleId: 'role-row-1',
        roleTypeId: 'frontend',
        placesCount: 2,
        minPlacesCount: 1,
        places: 0,
        placeUserIds: [],
        meta: { name: 'Frontend', description: '' },
        skills: [{ skillId: 'sk-1', skillName: 'React' }],
      },
    ],
    meta: { title: 'Старое название', description: 'Описание' },
    prdMeta: { prerequisites: 'p', projectGoal: 'g', keyFunctionality: ['a'] },
    repository: [],
    taskTracker: [],
    otherPlatforms: [],
    designEnvironment: [],
  }
}

const makeDto = (project: ProjectCardData, overrides: Partial<CreateProjectDto> = {}): CreateProjectDto =>
  ({
    type: 'Study',
    ownerId: project.ownerId,
    partnerId: project.partner.id,
    checkpoints: project.checkpoints.id,
    customCheckpoints: project.checkpoints.checkpoints.map(c => ({
      title: c.title,
      deadline: mapDateToBackendString(c.deadline),
    })),
    meta: { ...project.meta },
    primaryTagId: project.primaryTag.id,
    tagIds: project.tags.map(t => t.id),
    roles: project.roles.map(r => ({
      roleTypeId: r.roleTypeId!,
      placesCount: r.placesCount,
      minPlacesCount: r.minPlacesCount,
      skillIds: r.skills.map(s => s.skillId),
    })),
    repository: [],
    taskTracker: [],
    otherPlatforms: [],
    prdMeta: { ...project.prdMeta } as { prerequisites: string; projectGoal: string; keyFunctionality: string[] },
    ...overrides,
  }) as CreateProjectDto

describe('buildUpdateProjectPayload', () => {
  it('sends only type discriminator and title when only the title changes', () => {
    const original = makeProject()
    const next = makeDto(original, { meta: { ...original.meta, title: 'Новое название' } })

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({
      type: 'Study',
      title: 'Новое название',
    })
  })

  it('switches customer type and omits an unchanged internal customer', () => {
    const original = makeProject()
    const internal = makeDto(original, { partnerId: undefined, userPartnerId: 42 })
    expect(buildUpdateProjectPayload(internal, original, original.roles)).toEqual({ type: 'Study', userPartnerId: 42 })
    original.partner = { ...original.partner, id: '42', userPartnerId: 42 }
    expect(buildUpdateProjectPayload(internal, original, original.roles)).toEqual({})
    const external = makeDto(original, { partnerId: 'company1' })
    expect(buildUpdateProjectPayload(external, original, original.roles)).toEqual({ type: 'Study', partnerId: 'company1' })
  })

  it('returns empty object when nothing changed', () => {
    const original = makeProject()
    const next = makeDto(original)

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({})
  })

  it('attaches existing roleId and type when roles actually change', () => {
    const original = makeProject()
    const next = makeDto(original, {
      roles: [{ roleTypeId: 'frontend', placesCount: 3, minPlacesCount: 1, skillIds: ['sk-1'] }],
    })

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({
      type: 'Study',
      roles: [{ roleId: 'role-row-1', roleTypeId: 'frontend', placesCount: 3, minPlacesCount: 1, skillIds: ['sk-1'] }],
    })
  })
})
