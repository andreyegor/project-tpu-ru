import { describe, expect, it } from 'vitest'
import { createProjectSchema, getProjectStepErrors, type CreateProjectFormValues } from './projectValidation'
import { toCreateProjectDto } from './toCreateProjectDto'

const requirement = 'Описание функционального требования для продукта'.repeat(2)
const base = {
  ownerId: 5,
  partnerId: 'partner1',
  checkpoints: 'checkpoint-group',
  customCheckpoints: [],
  meta: { title: 'Проект по созданию новой платформы для студентов', description: 'Описание проекта. '.repeat(8) },
  primaryTag: 'primary',
  tags: ['additional'],
  roles: [{
    roleTypeId: 'designer', placesCount: 2, minPlacesCount: 1,
    meta: { name: 'Дизайнер', description: '' }, skills: [],
  }],
  extraFieldsForAll: { partnerName: 'Партнёр', primaryTagName: 'Тег', tags: ['Второй тег'] },
  links: [
    { platformId: 'repo', name: 'Репозиторий', category: 'Repository', link: 'https://example.com/repo' },
    { platformId: 'tracker', name: 'Трекер', category: 'TaskTracker', link: 'http://example.com/tasks' },
  ],
}

const studyPrd = {
  prerequisites: 'Предпосылки проекта для целевой аудитории. '.repeat(6),
  projectGoal: 'Описание цели проекта. '.repeat(6),
  keyFunctionality: [requirement, requirement],
}
const casePrd = {
  prerequisites: studyPrd.prerequisites,
  projectGoal: studyPrd.projectGoal,
  audience: [{ title: 'Студенты', description: requirement, minAge: 18, maxAge: 23 }],
  functional: [requirement, requirement],
  problemStatement: 'Постановка задачи для проекта. '.repeat(5),
}
const study: CreateProjectFormValues = { ...base, type: 'Study', prdMeta: studyPrd }
const caseProject: CreateProjectFormValues = { ...base, type: 'Case', prdMeta: casePrd }
const real: CreateProjectFormValues = {
  ...base,
  type: 'Real',
  prdMeta: {
    ...casePrd, productVision: studyPrd.projectGoal, businessGoal: studyPrd.projectGoal,
    keyFunctionality: studyPrd.keyFunctionality, nonFunctional: casePrd.functional,
    businessMetrics: casePrd.functional, projectPlan: [requirement.repeat(2), requirement.repeat(2)],
  },
}

describe('project wizard validation', () => {
  it('sends only the selected customer ID for each project type', () => {
    for (const project of [study, caseProject, real]) {
      const tags = new Set(['primary'])
      const internal = toCreateProjectDto({ ...project, partnerId: 'user:42' }, 5, tags)
      expect(internal.userPartnerId).toBe(42)
      expect(internal).not.toHaveProperty('partnerId')
      const external = toCreateProjectDto(project, 5, tags)
      expect(external.partnerId).toBe('partner1')
      expect(external).not.toHaveProperty('userPartnerId')
    }
  })

  it.each(['user:', 'user:1e2', 'user:2.5', 'user:42 ', 'user:2147483648', 'user:missing', 'short', 'bad:id00'])(
    'rejects malformed saved customer %s before it can become another ID',
    partnerId => {
      const invalid = { ...study, partnerId }
      expect(getProjectStepErrors(1, invalid)).toEqual({ partnerId: ['Выберите заказчика'] })
      expect(createProjectSchema.safeParse(invalid).success).toBe(false)
      expect(() => toCreateProjectDto(invalid, 5, new Set(['primary']))).toThrow('Выберите заказчика')
    },
  )

  it.each(['user:42', '12345678', 'org-_ABC'])('validates a saved customer %s', partnerId => {
    expect(createProjectSchema.safeParse({ ...study, partnerId }).success).toBe(true)
  })

  it.each([study, caseProject, real])('accepts the PRD fields for $type', (value) => {
    expect(createProjectSchema.safeParse(value).success).toBe(true)
    expect(getProjectStepErrors(2, value)).toEqual({})
  })

  it('rejects a PRD from a different project format', () => {
    expect(createProjectSchema.safeParse({ ...study, type: 'Case' }).success).toBe(false)
  })

  it('returns field paths for only the requested step', () => {
    const invalid = { ...study, partnerId: '', roles: [{ ...study.roles[0], minPlacesCount: 3 }] }
    expect(Object.keys(getProjectStepErrors(1, invalid))).toEqual(['partnerId'])
    expect(Object.keys(getProjectStepErrors(3, invalid))).toEqual(['roles.0.minPlacesCount'])
    expect(getProjectStepErrors(5, invalid)).toEqual({})
  })

  it('requires both a repository and a task tracker', () => {
    const [repository] = study.links
    const invalid = { ...study, links: [repository, { ...repository, platformId: 'other' }] }
    expect(Object.keys(getProjectStepErrors(4, invalid))).toEqual(['links'])
    expect(createProjectSchema.safeParse(invalid).success).toBe(false)
  })

  it('rejects resource links outside HTTP and HTTPS', () => {
    const [repository, tracker] = study.links
    const invalid = { ...study, links: [{ ...repository, link: 'ftp://example.com/repo' }, tracker] }
    expect(Object.keys(getProjectStepErrors(4, invalid))).toEqual(['links.0.link'])
  })
})

describe('project submission', () => {
  it('maps role skills and resources and keeps only distinct known additional tags', () => {
    const value: CreateProjectFormValues = {
      ...study,
      tags: ['primary', 'additional', 'removed', 'additional'],
      roles: [{ ...study.roles[0], skills: [{ id: 'skill', skillName: 'Профилирование' }] }],
      links: [...study.links, {
        platformId: 'design', name: 'Дизайн', category: 'DesignEnvironment', link: 'https://example.com/design',
      }],
    }
    const dto = toCreateProjectDto(value, 42, new Set(['primary', 'additional']))

    expect(dto).toMatchObject({
      type: 'Study', prdMeta: study.prdMeta, ownerId: 42, primaryTagId: 'primary', tagIds: ['additional'],
      roles: [{ roleTypeId: 'designer', placesCount: 2, minPlacesCount: 1, skillIds: ['skill'] }],
      repository: [{ platformId: 'repo', name: 'Репозиторий', url: 'https://example.com/repo' }],
      taskTracker: [{ platformId: 'tracker', name: 'Трекер', url: 'http://example.com/tasks' }],
      otherPlatforms: [{ platformId: 'design', name: 'Дизайн', url: 'https://example.com/design' }],
    })
    expect(dto).not.toHaveProperty('extraFieldsForAll')
  })

  it('rejects an unknown primary tag before submitting', () => {
    expect(() => toCreateProjectDto(study, 42, new Set(['additional']))).toThrow('Выберите актуальный основной тег')
  })
})

describe('audience segment count validation (PRD-08)', () => {
  const segment = (index: number) => ({
    title: `Сегмент ${index}`,
    description: requirement,
    minAge: 18,
    maxAge: 23,
  })

  it.each([
    ['Case', caseProject],
    ['Real', real],
  ] as const)('allows 1 to 3 segments and rejects 0 or 4 for %s projects', (_type, baseProject) => {
    const withCount = (count: number): CreateProjectFormValues => ({
      ...baseProject,
      prdMeta: {
        ...baseProject.prdMeta,
        audience: Array.from({ length: count }, (_, i) => segment(i + 1)),
      },
    } as CreateProjectFormValues)

    expect(getProjectStepErrors(2, withCount(1))['prdMeta.audience']).toBeUndefined()
    expect(getProjectStepErrors(2, withCount(3))['prdMeta.audience']).toBeUndefined()
    expect(getProjectStepErrors(2, withCount(0))['prdMeta.audience']).toBeDefined()
    expect(getProjectStepErrors(2, withCount(4))['prdMeta.audience']).toBeDefined()
  })
})
