import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { pkceService } from './pkce'

const storage = new Map<string, string>()

beforeEach(() => {
  storage.clear()
  vi.stubGlobal('sessionStorage', {
    getItem: (key: string) => storage.get(key) ?? null,
    setItem: (key: string, value: string) => storage.set(key, value),
    removeItem: (key: string) => storage.delete(key),
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

describe('PKCE login', () => {
  it('stores a verifier and derives a URL-safe SHA-256 challenge and state', async () => {
    const { challenge, state } = await pkceService.prepareAuth()
    const verifier = storage.get('code_verifier') ?? ''
    const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))
    const expected = btoa(String.fromCharCode(...new Uint8Array(hash))).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '')

    expect(verifier).toMatch(/^[A-Za-z0-9._~-]{64}$/)
    expect(state).toMatch(/^[A-Za-z0-9._~-]{32}$/)
    expect(state).toBe(storage.get('oauth_state'))
    expect(challenge).toBe(expected)
  })

  it('redirects with the originating site and challenge, keeping the verifier in the session', async () => {
    const assign = vi.fn<(url: string) => void>()
    const origin = 'https://projects.example.org:8000'
    vi.stubGlobal('window', { location: { origin, assign } })
    vi.stubEnv('VITE_TPU_OAUTH_CLIENT_ID', 'dev & test')
    await pkceService.startAuth()

    expect(assign).toHaveBeenCalledOnce()
    const url = new URL(assign.mock.calls[0][0])
    expect(url.origin + url.pathname).toBe('https://oauth.example.org/authorize')
    const { code_challenge, ...params } = Object.fromEntries(url.searchParams)
    expect(code_challenge).toMatch(/^[A-Za-z0-9_-]{43}$/)
    expect(params).toEqual({
      client_id: 'dev & test', redirect_uri: origin, response_type: 'code',
      state: storage.get('oauth_state'), code_challenge_method: 'S256'
    })
    expect(storage.get('code_verifier')).toHaveLength(64)
    expect(url.href).not.toContain(storage.get('code_verifier'))
  })

  it('does not start a session if the client is not configured', async () => {
    vi.stubEnv('VITE_TPU_OAUTH_CLIENT_ID', '')
    await expect(pkceService.startAuth()).rejects.toThrow('VITE_TPU_OAUTH_CLIENT_ID')
    expect(storage.size).toBe(0)
  })

  it('rejects missing or mismatched state without consuming the verifier', async () => {
    await pkceService.prepareAuth()

    expect(pkceService.parseCallback('?code=auth-code')).toBeNull()
    expect(pkceService.parseCallback('?code=auth-code&state=wrong')).toBeNull()
    expect(storage.has('code_verifier')).toBe(true)
  })

  it('consumes accepted callback state so the callback cannot be reused', async () => {
    const { state } = await pkceService.prepareAuth()
    const verifier = storage.get('code_verifier')
    const query = new URLSearchParams({ code: 'auth-code', state }).toString()

    expect(pkceService.parseCallback(query)).toEqual({ code: 'auth-code', codeVerifier: verifier })
    expect(pkceService.parseCallback(query)).toBeNull()
    expect(storage.size).toBe(0)
  })
})
