import '@testing-library/jest-dom/vitest'
import { cleanup, render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { admin, mockApi, type Routes } from '@tpu/test-utils'
import { afterEach, vi } from 'vitest'
import App from '@/app/App'
import { router } from '@/app/routes/router'
import { useToastsStore } from '@/entities/toast'
import { useAuthStore } from '@/entities/user'
import { api, queryClient } from '@/shared'

export const complaint = {
  id: 'c1', reporterId: 3, targetUserId: 4, reason: 'Спам', status: 'Pending',
  createdAt: '2026-03-10T00:00:00Z'
}

queryClient.setDefaultOptions({ queries: { retry: false } })

let transport: ReturnType<typeof mockApi> | undefined

export function backend(routes: Routes = {}) {
  transport = mockApi(api, {
    'GET /auth/status': { userID: 1 },
    'GET /users/me': admin,
    ...routes
  })
  return transport
}

export const dashboard = {
  'GET /projects': { hits: [], total: 0 },
  'GET /moderation/complaints': { items: [], total: 0 }
}

export async function visit(path: string, routes: Routes = {}) {
  vi.stubGlobal('ResizeObserver', class {
    observe = vi.fn()
    unobserve = vi.fn()
    disconnect = vi.fn()
  })
  HTMLElement.prototype.scrollTo = vi.fn()
  const server = backend(routes)
  const user = userEvent.setup({ delay: null })
  await router.navigate(path, { replace: true })
  document.body.innerHTML = '<div id="modal-root"></div>'
  render(<App />)
  return { ...server, user, router }
}

afterEach(() => {
  cleanup()
  queryClient.clear()
  useAuthStore.setState(useAuthStore.getInitialState(), true)
  useToastsStore.setState(useToastsStore.getInitialState(), true)
  document.documentElement.className = ''
  sessionStorage.clear()
  localStorage.clear()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
  const current = transport
  transport = undefined
  current?.restore()
})
