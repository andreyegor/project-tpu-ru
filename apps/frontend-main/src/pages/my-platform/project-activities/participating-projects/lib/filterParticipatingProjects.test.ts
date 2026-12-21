import { describe, expect, it } from 'vitest'
import { mapDraftToProjectCardData, type ProjectCardData, type ProjectStatus } from '@/entities/project'
import { getFilteredProjects } from './filterParticipatingProjects'

const makeProject = (id: string, status: ProjectStatus, deadline?: Date): ProjectCardData => {
  const base = mapDraftToProjectCardData({ type: 'Study' })!
  return {
    ...base,
    id,
    status,
    roles: [{
      roleId: 'r1',
      roleTypeId: 'dev',
      placesCount: 1,
      minPlacesCount: 0,
      places: 1,
      placeUserIds: [7],
      meta: { name: 'Dev', description: '' },
      skills: [],
    }],
    checkpoints: {
      id: 'cp',
      title: 'CP',
      checkpoints: deadline ? [{ title: 'Start', deadline }] : [],
    },
  }
}

describe('filterParticipatingProjects', () => {
  it('routes archived projects without dates into the undated bucket', () => {
    const completedNoDates = makeProject('p-no-date', 'Completed')
    const active = makeProject('p-active', 'InProgress')

    const course1 = getFilteredProjects([completedNoDates, active], { id: '7', grade: 2 }, 1, 2)
    expect(course1.activeProjects).toHaveLength(1)
    expect(course1.archivedProjects).toHaveLength(0)
    expect(course1.hasUndatedArchived).toBe(true)

    const other = getFilteredProjects([completedNoDates, active], { id: '7', grade: 2 }, 'other', 2)
    expect(other.archivedProjects.map(i => i.project.id)).toEqual(['p-no-date'])
  })

  it('matches archived projects to the expected study grade when dates are valid', () => {
    const now = new Date()
    const autumnYear = now.getMonth() > 6 ? now.getFullYear() : now.getFullYear() - 1
    const completedCurrentYear = makeProject('p-cur', 'Completed', new Date(autumnYear, 9, 1))

    const result = getFilteredProjects([completedCurrentYear], { id: '7', grade: 1 }, 1, 1)
    expect(result.archivedProjects.map(i => i.project.id)).toEqual(['p-cur'])
    expect(result.hasUndatedArchived).toBe(false)
  })
})
