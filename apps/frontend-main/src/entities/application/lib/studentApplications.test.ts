import { describe, expect, it } from 'vitest'
import type { Application } from '../model/types'
import { isActiveApplication, myApplicationsParams } from './studentApplications'

const application: Application = {
  applicationID: 'application', studentID: 2, roleID: 'role', projectId: 'project',
  createdAt: new Date('2026-09-01'), status: 'pending', applicationType: 'Application',
}

describe('student applications', () => {
  it.each([
    ['pending', true], ['approved', false], ['closed', false], ['rejected', false], ['cancelled', false],
  ] as const)('handles %s applications', (status, active) => {
    expect(isActiveApplication({ ...application, status })).toBe(active)
    expect(isActiveApplication({ ...application, status, applicationType: 'Invitation' })).toBe(false)
  })

  it('limits the request to the student’s applications for the requested project', () => {
    expect(myApplicationsParams(application.projectId)).toEqual({
      mode: 'AsStudent', type: 'Application', projectId: 'project', offset: 0, limit: 100,
    })
  })
})
