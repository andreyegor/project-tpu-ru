import type { Application } from '@/entities/application'

type FilteredApplications = {
  activeApplications: Application[]
  archivedApplications: Application[]
}

export const getFilteredApplications = (applications: Application[]): FilteredApplications => {
  const activeApplications: Application[] = []
  const archivedApplications: Application[] = []

  applications.forEach(application => {
    if (application.applicationType && application.applicationType !== 'Application') {
      return
    }
    const { status } = application

    if (status === 'pending') {
      activeApplications.push(application)
    } else if (status === 'closed' || status === 'cancelled' || status === 'rejected') {
      archivedApplications.push(application)
    }
  })

  archivedApplications.sort((a, b) => b.createdAt.getTime() - a.createdAt.getTime())

  return { activeApplications, archivedApplications }
}
