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
  it('sends only title when only the title changes', () => {
    const original = makeProject()
    const next = makeDto(original, { meta: { ...original.meta, title: 'Новое название' } })

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({
      title: 'Новое название',
    })
  })

  it('returns empty object when nothing changed', () => {
    const original = makeProject()
    const next = makeDto(original)

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({})
  })

  it('attaches existing roleId when roles actually change', () => {
    const original = makeProject()
    const next = makeDto(original, {
      roles: [{ roleTypeId: 'frontend', placesCount: 3, minPlacesCount: 1, skillIds: ['sk-1'] }],
    })

    expect(buildUpdateProjectPayload(next, original, original.roles)).toEqual({
      roles: [{ roleId: 'role-row-1', roleTypeId: 'frontend', placesCount: 3, minPlacesCount: 1, skillIds: ['sk-1'] }],
    })
  })
})

it('sends changed project fields without duplicating roles or tags', () => {
  const original = makeProject()
  const changed = makeDto(original, {
    type: 'Case',
    meta: { ...original.meta, description: 'Новое описание' },
    primaryTagId: 'new', tagIds: ['new', 'tag-2', 'tag-2'],
    partnerId: 'other', checkpoints: 'winter',
    customCheckpoints: [{ title: 'Отчёт', deadline: '2028-01-15' }],
    roles: [
      { roleTypeId: 'frontend', placesCount: 1, minPlacesCount: 1, skillIds: [] },
      { roleTypeId: 'frontend', placesCount: 2, minPlacesCount: 1, skillIds: [] }
    ],
    prdMeta: { prerequisites: 'Пример', audience: [], projectGoal: 'Найти аудиторию', functional: [], problemStatement: 'Описание' },
    taskTracker: [{ platformId: 'tasks', name: 'Задачи', url: 'https://example.org/tasks' }],
    repository: [{ platformId: 'repo', name: 'Код', url: 'https://example.org/source' }],
    otherPlatforms: [{ platformId: 'design', name: 'Макет', url: 'https://example.org/design' }]
  })
  expect(buildUpdateProjectPayload(changed, original, original.roles)).toEqual({
    type: 'Case', description: 'Новое описание', primaryTagId: 'new', tagIds: ['tag-2'],
    partnerId: 'other', checkpoints: 'winter', customCheckpoints: changed.customCheckpoints,
    roles: [{ ...changed.roles[0], roleId: 'role-row-1' }, changed.roles[1]],
    prdMeta: changed.prdMeta, taskTracker: changed.taskTracker, repository: changed.repository,
    otherPlatforms: changed.otherPlatforms
  })
})

it('recognizes identical design links and reordered role skills', () => {
  const original = makeProject()
  const link = { platformId: 'design', name: 'Макет', url: 'https://example.org/design' }
  original.otherPlatforms = [link]
  original.designEnvironment = [link]
  original.roles[0].skills.push({ skillId: 'sk-2', skillName: 'CSS' })
  const next = makeDto(original, { otherPlatforms: [link] })
  next.roles[0].skillIds.reverse()
  expect(buildUpdateProjectPayload(next, original)).toEqual({})
})
