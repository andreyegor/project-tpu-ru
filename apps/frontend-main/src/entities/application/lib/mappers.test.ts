import { expect, it } from 'vitest'
import { mapListApplicationsResponse, mapProjectApplication } from './mappers'
import type { ApplicationDto } from '../model/types'

const application: ApplicationDto = {
  applicationID: 'application',
  studentID: 5,
  roleID: 'role',
  projectID: 'project',
  createdAt: '2026-02-13T06:00:00Z',
  status: 'Pending',
  applicationType: 'Application',
}

it('normalizes date, status, and project ID from the application API', () => {
  expect(mapProjectApplication(application)).toMatchObject({
    applicationID: 'application',
    createdAt: new Date('2026-02-13T06:00:00Z'),
    projectId: 'project',
    status: 'pending',
  })
})

it('normalizes records without changing pagination', () => {
  expect(mapListApplicationsResponse({
    applications: [application, { ...application, applicationID: 'second', status: 'Cancelled' }],
    total: 20,
    offset: 5,
    limit: 2,
  })).toMatchObject({
    applications: [{ status: 'pending' }, { status: 'cancelled' }],
    total: 20,
    offset: 5,
    limit: 2,
  })
})
