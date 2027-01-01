import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { getAuthStatus, getUsers, login, logout, searchUserNames } from './requests'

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

  it('selects internal customers by ID and name without loading profiles or using email as a name', async () => {
    api.get.mockResolvedValueOnce({ data: { total: 25, users: [
      { userId: 10, meta: { firstName: 'Иван', lastName: 'Петров' }, email: 'private@example.org' },
      { userId: 11, meta: { firstName: '', lastName: '' }, email: 'hidden@example.org' },
    ] } })
    await expect(searchUserNames('Иван', 20)).resolves.toEqual({ nextOffset: 22, names: [
      { userId: 10, name: 'Иван Петров' },
      { userId: 11, name: 'Без имени' },
    ] })
    expect(api.get).toHaveBeenCalledOnce()
    expect(api.get).toHaveBeenCalledWith('/directory', { params: { query: 'Иван', limit: 20, offset: 20 } })
  })

  it('propagates the error from the app interceptor unchanged', async () => {
    const error = new Error('unauthorized')
    api.get.mockRejectedValueOnce(error)
    await expect(getAuthStatus()).rejects.toBe(error)
  })

  describe('logout', () => {
    const showcase = 'https://devproject.red.tpu.ru'
    const admin = 'https://adm.devproject.red.tpu.ru'
    const replace = vi.fn()
    const peerLogout = vi.fn()

    function browser(origin: string) {
      vi.stubGlobal('window', { location: { origin, replace } })
      vi.stubGlobal('fetch', peerLogout)
    }

    afterEach(() => {
      vi.unstubAllGlobals()
      vi.restoreAllMocks()
    })

    it.each([
      [showcase, admin],
      [admin, showcase]
    ])('revokes both sessions from %s before clearing SSO', async (origin, peer) => {
      browser(origin)
      const signal = new AbortController().signal
      const timeout = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(signal)
      await logout()
      expect(api.post).toHaveBeenCalledWith('/session/end', undefined, { withCredentials: true, timeout: 5000 })
      expect(timeout).toHaveBeenCalledWith(5000)
      expect(peerLogout).toHaveBeenCalledWith(`${peer}/api/auth/logout`, {
        method: 'POST', credentials: 'include', redirect: 'error', signal
      })
      expect(replace).toHaveBeenCalledWith(`${admin}/oauth2/clear`)
      expect(api.post).toHaveBeenCalledBefore(peerLogout)
      expect(peerLogout).toHaveBeenCalledBefore(replace)
    })

    it.each(['current', 'peer'])('still clears SSO if the %s request fails', async request => {
      browser(showcase)
      const failure = new Error('timeout')
      const failingPost = request === 'current' ? api.post : peerLogout
      failingPost.mockRejectedValueOnce(failure)
      await expect(logout()).rejects.toBe(failure)
      expect(api.post).toHaveBeenCalledOnce()
      expect(peerLogout).toHaveBeenCalledOnce()
      expect(replace).toHaveBeenCalledWith(`${admin}/oauth2/clear`)
    })

    it.each([
      'http://localhost:5173', 'https://project.tpu.ru', 'http://devproject.red.tpu.ru',
      `${admin}:8443`, `${showcase}.example.org`
    ])('only uses the configured local endpoint from %s', async origin => {
      browser(origin)
      await logout()
      expect(api.post).toHaveBeenCalledWith('/session/end')
      expect(peerLogout).not.toHaveBeenCalled()
      expect(replace).not.toHaveBeenCalled()
    })
  })
})
