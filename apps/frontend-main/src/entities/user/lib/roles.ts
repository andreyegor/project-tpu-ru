import { ROLE_WEIGHTS } from '../config/constants'
import { type User, type UserRole, type UserSwitchableRole } from '../model/types'

export const getHighestRole = (roles: UserRole[]): UserRole => {
  if (!roles.length) return { type: 'Default', weight: ROLE_WEIGHTS.Default }
  return roles.reduce((highest, current) => (current.weight > highest.weight ? current : highest))
}

export const getSwitchableRoles = (roles: UserRole[]): UserSwitchableRole[] => {
  const result = new Map<UserSwitchableRole['type'], UserSwitchableRole>()

  for (const role of roles) {
    if (role.type === 'Student' || role.type === 'Curator' || role.type === 'Moderator') {
      if (!result.has(role.type)) {
        result.set(role.type, role)
      }
    } else if (role.type === 'Mentor') {
      // Mentor shares the single Curator UI tab so there is never a separate "Ментор" tab.
      if (!result.has('Curator')) {
        result.set('Curator', { type: 'Curator', weight: ROLE_WEIGHTS.Curator })
      }
    }
  }

  return Array.from(result.values()).sort((a, b) => a.weight - b.weight)
}

export const isManagerRole = (roleType: UserSwitchableRole['type'] | null | undefined): boolean => {
  return roleType === 'Curator'
}

export const canCreateProjects = (user?: Pick<User, 'capabilities'> | null): boolean => {
  return Boolean(user?.capabilities?.includes('CanCreateProjects'))
}
