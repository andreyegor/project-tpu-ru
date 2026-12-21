import type { Application } from '@/entities/application'
import { isActiveParticipatingProject, type ProjectCardData } from '@/entities/project'
import type { UserCard } from '@/entities/user'

type ProjectRole = ProjectCardData['roles'][number]

interface ApplicationsPanelSources {
  roles: readonly ProjectRole[]
  team?: readonly UserCard[]
  applications?: readonly Application[]
  projects?: readonly Pick<ProjectCardData, 'status' | 'roles'>[]
}

export const toApplicationsPanelModel = ({ roles, team = [], applications = [], projects = [] }: ApplicationsPanelSources) => {
  const teamById = new Map(team.map(member => [member.userId, member]))
  const teamUserIds = [...new Set([...teamById.keys(), ...roles.flatMap(role => role.placeUserIds ?? [])])]
  const occupiedUserIds = new Set(teamUserIds)

  for (const application of applications) {
    if (application.status === 'approved') occupiedUserIds.add(application.studentID)
  }
  for (const project of projects) {
    if (!isActiveParticipatingProject(project)) continue
    for (const role of project.roles ?? []) {
      for (const userId of role.placeUserIds ?? []) occupiedUserIds.add(userId)
    }
  }

  const applicationsByRole = new Map<string, Application[]>()
  for (const application of applications) {
    if (application.applicationType === 'Application' && occupiedUserIds.has(application.studentID)) continue
    const roleApplications = applicationsByRole.get(application.roleID) ?? []
    roleApplications.push(application)
    applicationsByRole.set(application.roleID, roleApplications)
  }

  const totalByName = new Map<string, number>()
  const countByName = new Map<string, number>()
  for (const { meta: { name } } of roles) totalByName.set(name, (totalByName.get(name) ?? 0) + 1)
  const rolesWithOccurrence = roles.map(role => {
    const { name } = role.meta
    const occurrenceIndex = (countByName.get(name) ?? 0) + 1
    countByName.set(name, occurrenceIndex)
    return { ...role, occurrenceIndex, totalOccurrences: totalByName.get(name) ?? 1 }
  })

  const openRoles = []
  const occupiedRoleItems = []
  for (const role of rolesWithOccurrence) {
    if (role.placeUserIds?.length) {
      for (const userId of role.placeUserIds) {
        const user = teamById.get(userId) ?? { userId, email: '', meta: { firstName: '', lastName: '' } }
        occupiedRoleItems.push({ role, user })
      }
    } else if (role.places > 0) {
      // Старый формат мог сообщать число занятых мест без ID участников.
      const user = team.find(member => member.roles?.includes(role.meta.name))
      if (user) occupiedRoleItems.push({ role, user })
    } else {
      openRoles.push(role)
    }
  }

  const assignedUserIds = new Set(occupiedRoleItems.map(({ user }) => user.userId))
  const unassignedTeamMembers = team.filter(member => !assignedUserIds.has(member.userId))
  return { teamUserIds, occupiedUserIds, applicationsByRole, openRoles, occupiedRoleItems, unassignedTeamMembers }
}
