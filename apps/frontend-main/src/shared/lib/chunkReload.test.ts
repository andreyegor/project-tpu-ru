import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { isChunkLoadError, tryReloadOnChunkError } from './chunkReload'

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

describe('chunkReload', () => {
  const reloadSpy = vi.fn()

  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-23T12:00:00Z'))
    reloadSpy.mockClear()
    vi.stubGlobal('window', {
      sessionStorage: createMemoryStorage(),
      location: {
        reload: reloadSpy,
      },
    })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.useRealTimers()
  })

  it('recognizes dynamic import and chunk load errors', () => {
    expect(isChunkLoadError(new TypeError('Failed to fetch dynamically imported module: https://example.com/assets/foo.js'))).toBe(true)
    expect(isChunkLoadError(new Error('Importing a module script failed.'))).toBe(true)
    expect(isChunkLoadError('error loading dynamically imported module')).toBe(true)
    const chunkErr = new Error('Loading chunk 42 failed')
    chunkErr.name = 'ChunkLoadError'
    expect(isChunkLoadError(chunkErr)).toBe(true)
    expect(isChunkLoadError(new Error('Something else went wrong'))).toBe(false)
    expect(isChunkLoadError(null)).toBe(false)
  })

  it('reloads once and prevents immediate reload loop', () => {
    expect(tryReloadOnChunkError()).toBe(true)
    expect(reloadSpy).toHaveBeenCalledTimes(1)

    expect(tryReloadOnChunkError()).toBe(false)
    expect(reloadSpy).toHaveBeenCalledTimes(1)

    vi.advanceTimersByTime(16_000)
    expect(tryReloadOnChunkError()).toBe(true)
    expect(reloadSpy).toHaveBeenCalledTimes(2)
  })
})
