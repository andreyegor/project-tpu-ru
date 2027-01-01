import { describe, expect, it } from 'vitest'
import { calculateProjectDraftProgress, getDraftProgress } from './draftProgress'
import type { ProjectDraftValues } from './draft'

const filledFields: ProjectDraftValues = {
  meta: { title: 'Project', description: 'Project description' },
  primaryTag: 'web',
  tags: ['react'],
  partnerId: 'partner1',
  roles: [{ roleTypeId: 'developer', meta: { name: 'Developer' }, placesCount: 1 }],
  links: [{ link: 'https://example.com/code' }, { link: 'https://example.com/tasks' }],
}

const prdFields = {
  prerequisites: 'Requirements',
  projectGoal: 'Build a prototype',
  keyFunctionality: ['Sign in', 'Export data'],
  audience: [{ title: 'Students', description: 'Project members', minAge: 18, maxAge: 25 }],
  functional: ['Read data', 'Write data'],
  problemStatement: 'Describe the problem',
  productVision: 'Describe the product',
  businessGoal: 'Improve efficiency',
  nonFunctional: ['Fast search', 'Accessible forms'],
  businessMetrics: ['Retention', 'Active users'],
  projectPlan: ['Prototype', 'Pilot'],
}

describe('project draft progress', () => {
  it('starts at zero without a draft', () => {
    expect(getDraftProgress(null)).toEqual({ total: 0, steps: { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 } })
  })

  it.each(['Study', 'Case', 'Real'] as const)('reaches 100%% for a filled %s draft', (type) => {
    expect(calculateProjectDraftProgress({ ...filledFields, type, prdMeta: prdFields })).toEqual({
      total: 100,
      steps: { 1: 100, 2: 100, 3: 100, 4: 100, 5: 100 },
    })
  })

  it('counts required items and ignores blank values and incomplete rows', () => {
    expect(calculateProjectDraftProgress({
      type: 'Study',
      meta: { title: 'Project', description: '  ' },
      tags: ['web', ' '],
      roles: [...(filledFields.roles ?? []), { roleTypeId: 'tester', meta: { name: 'Tester' }, placesCount: 0 }],
      links: [{ link: 'https://example.com/code' }],
      prdMeta: { projectGoal: 'Build a prototype', keyFunctionality: ['Sign in'] },
    })).toEqual({
      total: 56,
      steps: { 1: 100, 2: 30, 3: 50, 4: 50, 5: 50 },
    })
  })

  it('uses a valid saved snapshot and recomputes a partially stored snapshot', () => {
    const progress = { total: 60, steps: { 1: 100, 2: 50, 3: 50, 4: 50, 5: 50 } }
    const updatedAt = '2026-03-03T12:00:00Z'

    expect(getDraftProgress({ data: { type: 'Case', progress }, updatedAt })).toEqual(progress)
    expect(getDraftProgress({
      data: { type: 'Case', progress: { total: 100, steps: { 1: 100 } } },
      updatedAt,
    })).toEqual({ total: 20, steps: { 1: 100, 2: 0, 3: 0, 4: 0, 5: 0 } })
  })
})
