import type { components } from '@tpu/api-client'

export type {
  AuthStatusResponse,
  GetUsersRequest,
  GetUsersResponse,
  OAuthExchangeParams
} from '@tpu/api-client'

export interface RoleTypeDto {
  id: string;
  name: string;
}

export type UpdateProfileMetaRequest = components['schemas']['UpdateProfileMetaRequest']
