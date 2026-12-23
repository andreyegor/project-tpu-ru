import type { User } from '../model/types'
import { ROUTES } from '@/shared'

export const USER_CAPABILITIES = {
  CanManageRoles: 'CanManageRoles',
  CanManagePartners: 'CanManagePartners',
  CanEditCheckpoints: 'CanEditCheckpoints',
  CanEditSkills: 'CanEditSkills',
  CanEditTags: 'CanEditTags',
  CanEditPlatforms: 'CanEditPlatforms',
  CanManageProjectRoleTypes: 'CanManageProjectRoleTypes',
  CanSearchAnyProjects: 'CanSearchAnyProjects',
  CanUpdateProjectStatus: 'CanUpdateProjectStatus',
  CanPromoteProject: 'CanPromoteProject',
  CanManageSystemSettings: 'CanManageSystemSettings',
  CanGradeAnySprintHours: 'CanGradeAnySprintHours',
  CanUnblockProjects: 'CanUnblockProjects',
  CanManageAnyProjectTeams: 'CanManageAnyProjectTeams',
  CanViewAnyUserScores: 'CanViewAnyUserScores',
  CanReviewProjects: 'CanReviewProjects',
  CanNotImplementAnyProject: 'CanNotImplementAnyProject',
  CanViewAnyReviewComment: 'CanViewAnyReviewComment',
  CanManageUserComplaints: 'CanManageUserComplaints',
  CanPendProjects: 'CanPendProjects'
} as const

export type UserCapability = (typeof USER_CAPABILITIES)[keyof typeof USER_CAPABILITIES]

/**
 * Capabilities that grant real Admin/Moderator panel functionality.
 * Bare Roop, Curator, Teacher, Student, Mentor accounts have none of these.
 */
export const ADMIN_PANEL_CAPABILITIES: readonly UserCapability[] = [
  USER_CAPABILITIES.CanManageRoles,
  USER_CAPABILITIES.CanManagePartners,
  USER_CAPABILITIES.CanEditCheckpoints,
  USER_CAPABILITIES.CanEditSkills,
  USER_CAPABILITIES.CanEditTags,
  USER_CAPABILITIES.CanEditPlatforms,
  USER_CAPABILITIES.CanManageProjectRoleTypes,
  USER_CAPABILITIES.CanSearchAnyProjects,
  USER_CAPABILITIES.CanUpdateProjectStatus,
  USER_CAPABILITIES.CanPromoteProject,
  USER_CAPABILITIES.CanManageSystemSettings,
  USER_CAPABILITIES.CanGradeAnySprintHours,
  USER_CAPABILITIES.CanUnblockProjects,
  USER_CAPABILITIES.CanManageAnyProjectTeams,
  USER_CAPABILITIES.CanViewAnyUserScores,
  USER_CAPABILITIES.CanReviewProjects,
  USER_CAPABILITIES.CanNotImplementAnyProject,
  USER_CAPABILITIES.CanViewAnyReviewComment,
  USER_CAPABILITIES.CanManageUserComplaints
]

export const hasCapability = (
  user: Pick<User, 'capabilities'> | null | undefined,
  capability: UserCapability
): boolean => Boolean(user?.capabilities?.includes(capability))

export const hasAnyCapability = (
  user: Pick<User, 'capabilities'> | null | undefined,
  capabilities: readonly UserCapability[]
): boolean => capabilities.some(cap => hasCapability(user, cap))

export const canAccessAdminPanel = (
  user: Pick<User, 'capabilities'> | null | undefined
): boolean => hasAnyCapability(user, ADMIN_PANEL_CAPABILITIES)

export const getFirstAllowedSettingsRoute = (
  user: Pick<User, 'capabilities'> | null | undefined
): string | null => {
  if (hasCapability(user, USER_CAPABILITIES.CanEditTags)) return ROUTES.SETTINGS.TAGS
  if (hasCapability(user, USER_CAPABILITIES.CanManagePartners)) return ROUTES.SETTINGS.PARTNERS
  if (hasCapability(user, USER_CAPABILITIES.CanEditCheckpoints)) return ROUTES.SETTINGS.CHECKPOINTS
  if (hasCapability(user, USER_CAPABILITIES.CanEditPlatforms)) return ROUTES.SETTINGS.PLATFORMS
  if (hasCapability(user, USER_CAPABILITIES.CanManageUserComplaints)) return ROUTES.SETTINGS.COMPLAINTS
  return null
}

export const hasAnySettingsAccess = (
  user: Pick<User, 'capabilities'> | null | undefined
): boolean => getFirstAllowedSettingsRoute(user) !== null
