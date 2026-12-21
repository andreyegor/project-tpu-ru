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

afterEach(() => vi.unstubAllGlobals())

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
