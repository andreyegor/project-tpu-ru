import type { Application } from '../model/types'

export interface ApplicationRoleSlot {
  roleId: string
  places?: number
  placeUserIds?: readonly number[]
}

export interface ActiveProjectSlots {
  status: string
  roles?: readonly Pick<ApplicationRoleSlot, 'placeUserIds'>[]
}

const ACTIVE_OCCUPYING_STATUSES = new Set([
  'InProgress',
  'Recruiting',
  'RecruitmentCompleted',
  'Pending',
  'NeedsRework',
  'Active',
])

export const isActiveOccupyingProjectStatus = (status: string): boolean =>
  ACTIVE_OCCUPYING_STATUSES.has(status)

export const isOpenApplicationRole = (role: ApplicationRoleSlot): boolean =>
  !(role.placeUserIds?.length) && !((role.places ?? 0) > 0)

export interface OccupiedUserIdsInput {
  roles: readonly Pick<ApplicationRoleSlot, 'placeUserIds'>[]
  teamUserIds?: readonly number[]
  applications?: readonly Pick<Application, 'studentID' | 'status'>[]
  projects?: readonly ActiveProjectSlots[]
}

export const collectOccupiedUserIds = ({
  roles,
  teamUserIds = [],
  applications = [],
  projects = [],
}: OccupiedUserIdsInput): Set<number> => {
  const occupiedUserIds = new Set<number>(teamUserIds)

  for (const role of roles) {
    for (const userId of role.placeUserIds ?? []) occupiedUserIds.add(userId)
  }
  for (const application of applications) {
    if (application.status === 'approved') occupiedUserIds.add(application.studentID)
  }
  for (const project of projects) {
    if (!isActiveOccupyingProjectStatus(project.status)) continue
    for (const role of project.roles ?? []) {
      for (const userId of role.placeUserIds ?? []) occupiedUserIds.add(userId)
    }
  }

  return occupiedUserIds
}

export interface CountActionableApplicationsInput {
  roles: readonly ApplicationRoleSlot[]
  teamUserIds?: readonly number[]
  applications?: readonly Pick<Application, 'roleID' | 'studentID' | 'status' | 'applicationType'>[]
  projects?: readonly ActiveProjectSlots[]
}

export const countActionableApplications = ({
  roles,
  teamUserIds,
  applications = [],
  projects,
}: CountActionableApplicationsInput): number => {
  const openRoleIds = new Set(roles.filter(isOpenApplicationRole).map(role => role.roleId))
  const occupiedUserIds = collectOccupiedUserIds({ roles, teamUserIds, applications, projects })

  let count = 0
  for (const application of applications) {
    if (application.applicationType !== 'Application') continue
    if (application.status !== 'pending') continue
    if (!openRoleIds.has(application.roleID)) continue
    if (occupiedUserIds.has(application.studentID)) continue
    count += 1
  }

  return count
}
