import { describe, expect, it } from 'vitest'
import { isSafeExternalUrl, normalizeExternalUrl } from './isSafeExternalUrl'

describe('external URLs', () => {
  it.each(['https://example.test/a', 'http://example.test:3000'])('allows %s', url => {
    expect(isSafeExternalUrl(url)).toBe(true)
    expect(normalizeExternalUrl(` ${url} `)).toBe(url)
  })

  it.each(['ftp://example.test', 'mailto:team@example.test', 'data:text/plain,x', ' ', 'https://'])('rejects %j', url => {
    expect(isSafeExternalUrl(url)).toBe(false)
    expect(normalizeExternalUrl(url)).toBeNull()
  })

  it('normalizes bare domains with paths', () => {
    expect(isSafeExternalUrl('example.test/work')).toBe(false)
    expect(normalizeExternalUrl(' example.test/work?q=1 ')).toBe('https://example.test/work?q=1')
  })
})
