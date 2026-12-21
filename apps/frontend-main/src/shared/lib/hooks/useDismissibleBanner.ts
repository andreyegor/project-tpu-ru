import { useCallback, useState } from 'react'

const DISMISSED_VALUE = '1'

export function readBannerDismissed(storageKey: string): boolean {
  try {
    return globalThis.localStorage.getItem(storageKey) === DISMISSED_VALUE
  } catch {
    return false
  }
}

export function writeBannerDismissed(storageKey: string): void {
  try {
    globalThis.localStorage.setItem(storageKey, DISMISSED_VALUE)
  } catch {
    // Ignore storage errors (private mode, quota, disabled storage).
  }
}

export function resolveBannerVisible(
  storageKey: string | null,
  dismissedKeys: Readonly<Record<string, true>>
): boolean {
  if (storageKey === null) return false
  return !(Boolean(dismissedKeys[storageKey]) || readBannerDismissed(storageKey))
}

export function useDismissibleBanner(storageKey: string | null) {
  const [dismissedKeys, setDismissedKeys] = useState<Record<string, true>>({})

  const isVisible = resolveBannerVisible(storageKey, dismissedKeys)

  const dismiss = useCallback(() => {
    if (storageKey === null) return
    writeBannerDismissed(storageKey)
    setDismissedKeys(prev =>
      prev[storageKey] ? prev : { ...prev, [storageKey]: true }
    )
  }, [storageKey])

  return {
    isVisible,
    dismiss,
  }
}
