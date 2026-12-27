import type { components, paths } from './schema'

export type { components, operations, paths } from './schema'

export type OAuthExchangeParams = paths['/auth/login']['post']['requestBody']['content']['application/json']
export type AuthStatusResponse = paths['/auth/status']['get']['responses'][200]['content']['application/json']
export type GetUsersRequest = NonNullable<paths['/users']['get']['parameters']['query']>
export type GetUsersResponse = paths['/users']['get']['responses'][200]['content']['application/json']
export type UserCardDto = components['schemas']['UserCard']
export type UserMessengers = components['schemas']['UserMessengers']
export type StudentScoreResponse = components['schemas']['StudentScoreResponse']

// Each application supplies its existing Axios instance, including session refresh and error handling.
interface Transport {
  get<T>(url: string, config?: { params: GetUsersRequest }): Promise<{ data: T }>
  post(url: string, body?: OAuthExchangeParams, config?: { timeout?: number; withCredentials?: boolean }): Promise<unknown>
}

const DEV_SHOWCASE = 'https://devproject.red.tpu.ru'
const DEV_ADMIN = 'https://adm.devproject.red.tpu.ru'
const LOGOUT_TIMEOUT_MS = 5_000

async function logout(http: Transport, endpoint: string): Promise<void> {
  const origin = typeof window === 'undefined' ? undefined : window.location.origin
  if (origin !== DEV_SHOWCASE && origin !== DEV_ADMIN) {
    await http.post(endpoint)
    return
  }

  // Dev cookies are host-only. Revoke both sessions while the gateway still allows API requests.
  const peer = origin === DEV_SHOWCASE ? DEV_ADMIN : DEV_SHOWCASE
  try {
    await http.post(endpoint, undefined, { withCredentials: true, timeout: LOGOUT_TIMEOUT_MS })
  } finally {
    try {
      await fetch(`${peer}/api/auth/logout`, {
        method: 'POST',
        credentials: 'include',
        redirect: 'error',
        signal: AbortSignal.timeout(LOGOUT_TIMEOUT_MS)
      })
    } finally {
      window.location.replace(`${DEV_ADMIN}/oauth2/clear`)
    }
  }
}

export interface UserClientOptions {
  loginTimeoutMs?: number
}

type UserEndpoints = Record<'LOGIN' | 'LOGOUT' | 'STATUS' | 'USERS', string>

export function createUserClient(
  http: Transport,
  endpoints: UserEndpoints,
  options?: UserClientOptions
) {
  return {
    login: async (params: OAuthExchangeParams): Promise<void> => {
      if (options?.loginTimeoutMs !== undefined) {
        await http.post(endpoints.LOGIN, params, { timeout: options.loginTimeoutMs })
      } else {
        await http.post(endpoints.LOGIN, params)
      }
    },
    logout: () => logout(http, endpoints.LOGOUT),
    getAuthStatus: async () => {
      const { data } = await http.get<AuthStatusResponse>(endpoints.STATUS)
      return data
    },
    getUsers: async (params: GetUsersRequest) => {
      const { data } = await http.get<GetUsersResponse>(endpoints.USERS, { params })
      return data
    }
  }
}
