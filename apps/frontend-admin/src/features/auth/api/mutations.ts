import {
  useMutation,
  useQueryClient,
  type UseMutationResult
} from '@tanstack/react-query'
import type { AxiosError } from 'axios'
import { pkceService } from '../lib/pkce'
import {
  login,
  logout,
  useAuthStore,
  type OAuthExchangeParams
} from '@/entities/user'

export const LOGOUT_SYNC_KEY = 'auth:logout_ts'

export const useLogin = (): UseMutationResult<
  void,
  AxiosError,
  OAuthExchangeParams
> => {
  const queryClient = useQueryClient()
  const setStatus = useAuthStore(state => state.setStatus)
  const setLoggedOut = useAuthStore(state => state.setLoggedOut)

  return useMutation({
    mutationFn: login,
    onSuccess: () => {
      queryClient.clear()
      setLoggedOut(false)
      setStatus('authenticated')
      pkceService.clear()
    }
  })
}

export const useLogout = (): UseMutationResult<void, AxiosError, void> => {
  const queryClient = useQueryClient()
  const setStatus = useAuthStore(state => state.setStatus)
  const setLoggedOut = useAuthStore(state => state.setLoggedOut)

  return useMutation({
    mutationFn: logout,
    onSettled: () => {
      queryClient.clear()
      setLoggedOut(true)
      setStatus('unauthenticated')
      try {
        localStorage.setItem(LOGOUT_SYNC_KEY, String(Date.now()))
      } catch {
        // Ignore storage restrictions
      }
    }
  })
}
