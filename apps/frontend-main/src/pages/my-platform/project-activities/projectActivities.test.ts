import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Application } from '@/entities/application'
import type { ProjectCardData, ProjectStatus } from '@/entities/project'
import { getFilteredApplications } from './my-applications/lib/getFilteredApplications'
import { getFilteredProjects } from './participating-projects/lib/filterParticipatingProjects'
import { getSortedProjects } from './project-moderation/lib/getSortedProjects'

const makeProject = (id: string, status: ProjectStatus, deadline = new Date(2025, 8, 10)): ProjectCardData => ({
  id, type: 'Study', tags: [], primaryTag: { id: '', name: '', groupId: '' }, ownerId: 1,
  partner: { id: 'partner', name: '', profilePicture: '' }, status, meta: { title: id, description: '' },
  checkpoints: { id: 'checkpoints', title: '', checkpoints: [{ title: 'Открытие', deadline }] },
  roles: [{ roleId: 'role', roleTypeId: 'fallback', placesCount: 1, minPlacesCount: 0, places: 0, placeUserIds: [], meta: { name: '', description: '' }, skills: [] }],
  prdMeta: { projectGoal: '' }, isLiked: false, isPromoted: false, hasMyReview: false, liked: false,
})

const makeApplication = (status: Application['status'], year: number, applicationType: Application['applicationType'] = 'Application'): Application => ({
  applicationID: `${status}-${year}-${applicationType}`, studentID: 7, roleID: 'role', projectId: 'project',
  createdAt: new Date(year, 0, 15), status, applicationType,
})

afterEach(() => vi.useRealTimers())

describe('my applications', () => {
  it('keeps pending applications and preserves closed statuses across calendar years', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 11, 10))
    const active = makeApplication('pending', 2025)
    const archived = (['closed', 'cancelled', 'rejected'] as const).map(status => makeApplication(status, 2026))
    const prevYearCancelled = makeApplication('cancelled', 2025)

    expect(getFilteredApplications([
      active, ...archived, prevYearCancelled, makeApplication('approved', 2026),
      makeApplication('pending', 2026, 'Invitation'), makeApplication('rejected', 2026, 'Invitation'),
    ])).toEqual({ activeApplications: [active], archivedApplications: [...archived, prevYearCancelled] })
  })
})

describe('participating projects', () => {
  it('keeps active projects and selects only archives from the requested academic year', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 10, 30))
    const active = makeProject('active', 'InProgress')
    active.roles.push({ ...active.roles[0], roleId: 'student-role', roleTypeId: undefined, placeUserIds: [7] })
    const autumn = makeProject('autumn', 'Completed')
    const spring = makeProject('spring', 'NotImplemented', new Date(2026, 2, 10))
    const nextYear = makeProject('next-year', 'Archived', new Date(2026, 8, 10))

    expect(getFilteredProjects([active, autumn, spring, nextYear], { id: '7', grade: 2 }, 1)).toEqual({
      activeProjects: [{ project: active, competencyId: 'student-role' }],
      archivedProjects: [{ project: autumn, competencyId: 'fallback' }, { project: spring, competencyId: 'fallback' }],
      hasUndatedArchived: false,
    })
  })

  it('leaves archive empty when the student’s grade is unavailable', () => {
    expect(getFilteredProjects([makeProject('past', 'Completed')], { id: '7' }, 1).archivedProjects).toEqual([])
  })
})

describe('project moderation', () => {
  it('sorts by moderation priority while keeping equal priorities and the original list in order', () => {
    const projects = [
      makeProject('active', 'InProgress'), makeProject('rejected', 'Rejected'),
      makeProject('pending-1', 'Pending'), makeProject('rework', 'NeedsRework'), makeProject('pending-2', 'Pending'),
    ]
    expect(getSortedProjects(projects).map(project => project.id)).toEqual([
      'pending-1', 'pending-2', 'rework', 'rejected', 'active',
    ])
    expect(projects[0].id).toBe('active')
  })
})
