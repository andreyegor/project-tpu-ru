import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  readBannerDismissed,
  resolveBannerVisible,
  writeBannerDismissed,
} from './useDismissibleBanner'

function createMemoryStorage() {
  const store = new Map<string, string>()
  return {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => {
      store.set(key, value)
    },
    removeItem: (key: string) => {
      store.delete(key)
    },
    clear: () => {
      store.clear()
    },
  }
}

describe('useDismissibleBanner helpers', () => {
  const key = 'banner:curator-grading-reminder:dismissed:user-1'

  beforeEach(() => {
    vi.stubGlobal('localStorage', createMemoryStorage())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows banner on first visit when key is absent in localStorage', () => {
    expect(resolveBannerVisible(key, {})).toBe(true)
  })

  it('persists dismissal in localStorage and hides banner on subsequent visits', () => {
    writeBannerDismissed(key)

    expect(globalThis.localStorage.getItem(key)).toBe('1')
    expect(resolveBannerVisible(key, {})).toBe(false)
  })

  it('keeps banner visible for a different user key', () => {
    writeBannerDismissed(key)

    expect(resolveBannerVisible('banner:curator-grading-reminder:dismissed:user-2', {})).toBe(true)
  })

  it('hides banner when storageKey is null', () => {
    expect(resolveBannerVisible(null, {})).toBe(false)
  })

  it('falls back gracefully when localStorage throws', () => {
    vi.stubGlobal('localStorage', {
      getItem: () => {
        throw new Error('storage disabled')
      },
      setItem: () => {
        throw new Error('storage disabled')
      },
    })

    expect(readBannerDismissed(key)).toBe(false)
    expect(() => writeBannerDismissed(key)).not.toThrow()
    expect(resolveBannerVisible(key, { [key]: true })).toBe(false)
  })
})
