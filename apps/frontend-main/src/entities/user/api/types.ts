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

export interface UpdateProfileMetaRequest {
  bio?: string;
  interests?: string;
  messengers?: {
    element?: string | null;
    telegram?: string | null;
    vk?: string | null;
  };
  portfolioLink?: string | null;
  skills?: {
    roleTypeId: string;
    skillIds: string[];
  }[];
}
