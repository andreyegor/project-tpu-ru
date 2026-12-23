const CHUNK_RELOAD_STORAGE_KEY = 'tpu:chunk-reload-ts'
const CHUNK_RELOAD_COOLDOWN_MS = 15_000

const CHUNK_ERROR_PATTERNS = [
  'failed to fetch dynamically imported module',
  'importing a module script failed',
  'error loading dynamically imported module',
  'chunkloaderror',
]

export const isChunkLoadError = (error: unknown): boolean => {
  const message = (() => {
    if (error instanceof Error) {
      return `${error.name} ${error.message}`
    }
    if (typeof error === 'string') {
      return error
    }
    if (error && typeof error === 'object' && 'message' in error && typeof error.message === 'string') {
      return error.message
    }
    return ''
  })().toLowerCase()

  return CHUNK_ERROR_PATTERNS.some((pattern) => message.includes(pattern))
}

export const tryReloadOnChunkError = (): boolean => {
  try {
    const lastReloadRaw = window.sessionStorage.getItem(CHUNK_RELOAD_STORAGE_KEY)
    const now = Date.now()

    if (lastReloadRaw) {
      const lastReloadTs = Number(lastReloadRaw)
      if (Number.isFinite(lastReloadTs) && now - lastReloadTs < CHUNK_RELOAD_COOLDOWN_MS) {
        return false
      }
    }

    window.sessionStorage.setItem(CHUNK_RELOAD_STORAGE_KEY, String(now))
    window.location.reload()
    return true
  } catch {
    return false
  }
}
