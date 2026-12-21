import '@testing-library/jest-dom/vitest'
import { cleanup, configure, render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { failure, mockApi, points, project, roleType, student, tag, type Routes } from '@tpu/test-utils'
import { afterEach, vi } from 'vitest'
import App from '@/app/App'
import { router } from '@/app/router'
import { useFilterStore } from '@/features/filter'
import { useSkillsStore } from '@/features/my-competencies'
import { useAuthStore, usePreferencesStore } from '@/entities/user'
import { api, queryClient, resetRefreshDeadCoolOff } from '@/shared/api'
import { useModalStore, usePageHistoryStore } from '@/shared/model'

configure({ asyncUtilTimeout: 2500 })
queryClient.setDefaultOptions({ queries: { retry: false } })

export const study = { ...project, type: 'Study' }
export const mentor = { ...student, userId: 1, email: 'mentor@example.org', roles: { Mentor: {} },
  meta: { ...student.meta, firstName: 'Мария', lastName: 'Орлова' } }
export const guest = { 'GET /auth/status': failure(401) }
export const catalog = {
  'GET /projects': { hits: [study], total: 1 },
  'GET /role-types': [roleType],
  'GET /tags': [{ groupId: tag.groupId, groupName: 'Технологии', tags: [tag] }]
}
export const emptyProjects = { total: 0, hits: [] }
export const home = {
  'GET /users/me/scores': { userId: 2, totalScore: 33 },
  'GET /me/projects/participating': emptyProjects,
  'GET /me/projects/liked': emptyProjects,
  'GET /projects/checkpoints/current': points,
  'GET /projects': emptyProjects
}

let transport: ReturnType<typeof mockApi> | undefined

export function backend(routes: Routes = {}) {
  transport = mockApi(api, {
    'GET /auth/status': { userID: student.userId },
    'GET /users/me': student,
    'GET /applications': { applications: [], total: 0, offset: 0, limit: 20 },
    ...routes
  })
  return transport
}

export function browser(width = 1280) {
  vi.stubGlobal('innerWidth', width)
  vi.stubGlobal('matchMedia', (media: string) => {
    const [, bound, pixels] = /(max|min)-width:\s*(\d+)px/.exec(media) ?? []
    return {
      media,
      matches: bound === 'max' ? width <= Number(pixels) : width >= Number(pixels),
      addListener: vi.fn(), removeListener: vi.fn(), addEventListener: vi.fn(), removeEventListener: vi.fn()
    }
  })
  vi.stubGlobal('ResizeObserver', class {
    observe = vi.fn()
    unobserve = vi.fn()
    disconnect = vi.fn()
  })
  vi.stubGlobal('scrollTo', vi.fn())
  HTMLElement.prototype.scrollIntoView = vi.fn()
  HTMLElement.prototype.scrollTo = vi.fn()
  HTMLElement.prototype.scrollBy = vi.fn()
}

export async function visit(path: string, routes: Routes = {}, width?: number) {
  browser(width)
  const server = backend(routes)
  const user = userEvent.setup({ delay: null })
  await router.navigate(path, { replace: true })
  render(<App />)
  return { ...server, user, router }
}

afterEach(() => {
  cleanup()
  queryClient.clear()
  resetRefreshDeadCoolOff()
  useAuthStore.setState(useAuthStore.getInitialState(), true)
  usePreferencesStore.getState().reset()
  useFilterStore.setState(useFilterStore.getInitialState(), true)
  usePageHistoryStore.setState(usePageHistoryStore.getInitialState(), true)
  useModalStore.setState(useModalStore.getInitialState(), true)
  useSkillsStore.setState(useSkillsStore.getInitialState(), true)
  document.body.style.cssText = ''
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

export const application = {
  applicationID: 'app1', studentID: 2, roleID: 'dev-role', projectID: study.id,
  createdAt: '2026-03-10T12:00:00Z', status: 'Pending', applicationType: 'Application'
}

export const available = { ...study, roles: [{ ...study.roles[0], places: [] }] }
export const projectDetails = {
  'GET /projects/project1': available,
  'GET /projects/project1/team': [],
  'GET /users/1': mentor,
  'GET /users/2': student,
  'GET /me/projects/participating': emptyProjects,
  'GET /platforms': []
}
