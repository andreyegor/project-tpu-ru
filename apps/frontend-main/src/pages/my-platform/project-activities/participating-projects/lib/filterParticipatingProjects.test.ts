import { afterEach, describe, expect, it, vi } from 'vitest'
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
  afterEach(() => {
    vi.useRealTimers()
  })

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

  it.each([new Date(2026, 10, 15), new Date(2027, 0, 1), new Date(2027, 6, 31)])(
    'keeps the autumn project in the same grade on %s',
    now => {
      vi.useFakeTimers()
      vi.setSystemTime(now)
      const current = makeProject('current', 'Completed', new Date(2026, 9, 1))
      const previous = makeProject('previous', 'Completed', new Date(2026, 3, 1))
      const student = { id: '7', grade: 2 }

      const result = getFilteredProjects([current, previous], student, 2)
      expect(result.archivedProjects.map(i => i.project.id)).toEqual(['current'])
      expect(result.hasUndatedArchived).toBe(false)
      expect(getFilteredProjects([current, previous], student, 1).archivedProjects.map(i => i.project.id))
        .toEqual(['previous'])
      expect(getFilteredProjects([current], { id: '7', grade: 1 }, 1).archivedProjects).toHaveLength(1)
    }
  )
})
