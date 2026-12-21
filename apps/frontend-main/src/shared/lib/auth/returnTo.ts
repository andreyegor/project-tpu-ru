const RETURN_TO_KEY = 'auth:return_to'

const isSafeInternalPath = (url: string): boolean => {
  return url.startsWith('/') && !url.startsWith('//') && url !== '/login'
}

export const saveReturnTo = (url: string): void => {
  if (!isSafeInternalPath(url)) return
  try {
    sessionStorage.setItem(RETURN_TO_KEY, url)
  } catch {
    // Ignore storage quota/privacy mode errors
  }
}

export const consumeReturnTo = (): string | null => {
  try {
    const value = sessionStorage.getItem(RETURN_TO_KEY)
    sessionStorage.removeItem(RETURN_TO_KEY)
    if (value && isSafeInternalPath(value)) {
      return value
    }
    return null
  } catch {
    return null
  }
}
