// @vitest-environment jsdom
import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { admin, failure, project } from '@tpu/test-utils'
import { expect, it } from 'vitest'
import { backend } from './app'
import { useLogin, useLogout } from '@/features/auth'
import {
  getStatusTranslation, toApiStatus, useProjectsByName, useProjectsStatusCounts, useUserProjects
} from '@/entities/project'
import { useAuthStore, userKeys } from '@/entities/user'
import { queryClient } from '@/shared'

function wrapper({ children }: { children: ReactNode }) {
  return <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
}

it('после входа убирает одноразовые данные, после выхода очищает кеш и флаг авторизации', async () => {
  const { requests } = backend({ 'POST /auth/login': null, 'POST /auth/logout': null })
  sessionStorage.setItem('code_verifier', 'one-time-code')
  sessionStorage.setItem('oauth_state', 'state')
  useAuthStore.setState({ status: 'unauthenticated', isLoggedOut: true })
  const { result } = renderHook(() => ({ login: useLogin(), logout: useLogout() }), { wrapper })
  const params = { code: 'local-admin', codeVerifier: 'one-time-code' }
  await act(() => result.current.login.mutateAsync(params))
  expect(requests('POST /auth/login').map(r => r.body)).toEqual([params])
  expect(useAuthStore.getState()).toMatchObject({ status: 'authenticated', isLoggedOut: false })
  expect(sessionStorage.getItem('code_verifier')).toBeNull()
  expect(sessionStorage.getItem('oauth_state')).toBeNull()
  queryClient.setQueryData(userKeys.me(), admin)
  await act(() => result.current.logout.mutateAsync())
  expect(requests('POST /auth/logout')).toHaveLength(1)
  expect(queryClient.getQueryData(userKeys.me())).toBeUndefined()
  expect(useAuthStore.getState()).toMatchObject({ status: 'unauthenticated', isLoggedOut: true })
})

it('не переводит гостя в авторизованное состояние при недоступном обмене кода', async () => {
  backend({ 'POST /auth/login': failure(502) })
  useAuthStore.setState({ status: 'unauthenticated', isLoggedOut: true })
  const { result } = renderHook(() => useLogin(), { wrapper })
  await act(async () => {
    await expect(result.current.mutateAsync({ code: 'expired', codeVerifier: 'test' })).rejects.toMatchObject({
      response: { status: 502 }
    })
  })
  expect(useAuthStore.getState()).toMatchObject({ status: 'unauthenticated', isLoggedOut: true })
})

it('объединяет старые и актуальные статусы в сводке, когда все проекты поместились на одну страницу', async () => {
  const hits = ['Active', 'InProgress', 'Approved', 'Recruiting', 'Archived', 'Pending'].map((status, i) => ({
    ...project, id: 'item' + i, status
  }))
  const { requests } = backend({ 'GET /projects': { hits, total: hits.length } })
  const { result } = renderHook(() => useProjectsStatusCounts(['active', 'approved', 'archived']), { wrapper })
  await waitFor(() => expect(result.current.data).toEqual({ inprogress: 2, recruiting: 2, completed: 1 }))
  expect(requests('GET /projects')).toHaveLength(1)
})

it.each([
  ['active', 'Активен', 'InProgress'],
  ['approved', 'Одобрен', 'Recruiting'],
  ['archived', 'В архиве', 'Completed']
] as const)('отображает прежний статус %s и преобразует его для запроса', (status, label, api) => {
  expect(getStatusTranslation(status)).toBe(label)
  expect(toApiStatus(status)).toBe(api)
})

it('передаёт несколько фильтров списком и пропускает пустые значения и некорректные ID', async () => {
  const { requests } = backend({ 'GET /projects': { hits: [], total: 0 } })
  const { result } = renderHook(() => useProjectsByName({
    query: 'Проект', status: ['recruiting', 'NeedsRework', ' '],
    projectType: ['Study', ' Real '], userId: ['2', 'abc', '5'], managerId: ['1', 'none'],
    tagId: [' dev ', '', 'web'], offset: 10, limit: 5
  }), { wrapper })
  await waitFor(() => expect(result.current.isSuccess).toBe(true))
  expect(requests('GET /projects').map(r => r.params)).toEqual([{
    q: 'Проект', status: ['Recruiting', 'NeedsRework'], projectType: ['Study', 'Real'],
    userId: [2, 5], managerId: 1, tagId: ['dev', 'web'], offset: 10, limit: 5
  }])
})

it('для нечислового ID профиля возвращает пустой список без запроса всех проектов', async () => {
  const { calls } = backend()
  const { result } = renderHook(() => useUserProjects('missing', { offset: 0, limit: 10 }), { wrapper })
  await waitFor(() => expect(result.current.data).toEqual({ projects: [], total: 0 }))
  expect(calls).toHaveLength(0)
})
