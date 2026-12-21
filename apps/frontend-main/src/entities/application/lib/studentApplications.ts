import type { Application, GetApplicationsQueryParams } from '../model/types'

export const isActiveApplication = (application: Application): boolean =>
  application.applicationType === 'Application' &&
  (application.status === 'pending' || application.status === 'approved')

export const myApplicationsParams = (projectId: string): GetApplicationsQueryParams => ({
  mode: 'AsStudent',
  type: 'Application',
  projectId,
  offset: 0,
  limit: 100,
})
