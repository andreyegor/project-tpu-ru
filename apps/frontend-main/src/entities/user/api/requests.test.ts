import { beforeEach, describe, expect, it, vi } from 'vitest'
import { getAuthStatus, getUsers, login, logout } from './requests'

const api = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/shared/api', () => ({ api }))
vi.mock('@/shared/config', () => ({
  ENDPOINTS: {
    LOGIN: '/session/start',
    LOGOUT: '/session/end',
    STATUS: '/session/status',
    USERS: '/directory'
  }
}))

describe('shared user client', () => {
  beforeEach(() => {
    vi.resetAllMocks()
  })

  it('uses the app transport and configured endpoints for the session', async () => {
    const body = { code: 'test-code', codeVerifier: 'test-verifier' }
    api.get.mockResolvedValueOnce({ data: { userID: 7 } })
    await login(body)
    expect(api.post).toHaveBeenCalledWith('/session/start', body, { timeout: 15_000 })
    await expect(getAuthStatus()).resolves.toEqual({ userID: 7 })
    expect(api.get).toHaveBeenCalledWith('/session/status')
    await logout()
    expect(api.post).toHaveBeenCalledWith('/session/end')
  })

  it('keeps search pagination when the results array is absent', async () => {
    api.get.mockResolvedValueOnce({ data: { total: 3, offset: 20, limit: 20 } })
    await expect(getUsers({ query: 'demo', offset: 20 })).resolves.toEqual({ users: [], total: 3 })
    expect(api.get).toHaveBeenCalledWith('/directory', {
      params: { query: 'demo', offset: 20, limit: 20 }
    })
  })

  it('propagates the error from the app interceptor unchanged', async () => {
    const error = new Error('unauthorized')
    api.get.mockRejectedValueOnce(error)
    await expect(getAuthStatus()).rejects.toBe(error)
  })
})
