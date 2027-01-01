export { queryKeys as userKeys } from './api/queryKeys'
export { getAuthStatus, login, logout, getUsers, getMyScores } from './api/requests'
export { useAuthStatus, useMe, useUserById, useSearchUserNames, useSearchUsers, useMyScores, useUpdateProfileMeta } from './api/queries'
export { type AuthStatusResponse, type OAuthExchangeParams, type GetUsersRequest, type GetUsersResponse } from './api/types'
export { useAuthStore, type AuthStatus, type AuthErrorInfo } from './model/store/useAuthStore'
export { usePreferencesStore } from './model/store/usePreferencesStore'
export type {
  CompetenceDto,
  Messengers,
  MessengerType,
  StudentScoreResponse,
  User,
  UserBase,
  UserBaseDto,
  UserCard,
  UserCardDto,
  UserDto,
  UserRole,
  UserSwitchableRole,
} from './model/types'
export { getHighestRole, getSwitchableRoles, isManagerRole, canCreateProjects } from './lib/roles'
export { useIsProfileFilled } from './lib/useIsProfileFilled.ts'
export { getAvatarRoleInfo } from './lib/getAvatarRoleInfo.ts'
export { placeholderUser, ROLES_TRANSLATIONS } from './config/constants'
export { Avatar, TeamUserCard, UserGroup, UserGroupSkeleton, UserRow, UserRowSkeleton } from './ui'
