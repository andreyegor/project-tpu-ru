import { describe, expect, it } from 'vitest'
import type { Application } from '@/entities/application'
import { getFilteredApplications } from './getFilteredApplications'

const makeApplication = (overrides: Partial<Application>): Application => ({
  applicationID: 'app-1',
  applicationType: 'Application',
  projectId: 'proj-1',
  roleID: 'role-1',
  status: 'pending',
  studentID: 1,
  createdAt: new Date(),
  ...overrides,
})

describe('getFilteredApplications (ARC-03)', () => {
  it('keeps archived applications from previous calendar years sorted newest-first', () => {
    const prevYear = new Date().getFullYear() - 1
    const decClosed = makeApplication({
      applicationID: 'dec-closed',
      status: 'closed',
      createdAt: new Date(prevYear, 11, 20),
    })
    const prevCancelled = makeApplication({
      applicationID: 'prev-cancelled',
      status: 'cancelled',
      createdAt: new Date(prevYear, 10, 5),
    })
    const janRejected = makeApplication({
      applicationID: 'jan-rejected',
      status: 'rejected',
      createdAt: new Date(prevYear + 1, 0, 10),
    })
    const activePending = makeApplication({
      applicationID: 'active-pending',
      status: 'pending',
      createdAt: new Date(prevYear + 1, 0, 15),
    })

    const result = getFilteredApplications([prevCancelled, decClosed, janRejected, activePending])

    expect(result.activeApplications.map(a => a.applicationID)).toEqual(['active-pending'])
    expect(result.archivedApplications.map(a => a.applicationID)).toEqual([
      'jan-rejected',
      'dec-closed',
      'prev-cancelled',
    ])
  })
})
