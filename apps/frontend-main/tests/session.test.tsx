// @vitest-environment jsdom
import { act, renderHook, screen, waitFor } from '@testing-library/react'
import { failure, student } from '@tpu/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { backend, catalog, guest, home, visit } from './app'
import { AppProvider } from '@/app/providers'
import { pkceService, useLogout, useProactiveTokenRefresh } from '@/features/auth'
import { projectQueryKeys } from '@/entities/project'
import { useAuthStore, usePreferencesStore, userKeys } from '@/entities/user'
import { api, queryClient, recordAuthSuccess, refreshSession, rejectAuthQueue } from '@/shared/api'
import { consumeReturnTo, saveReturnTo } from '@/shared/lib'

describe('Маршруты и сессия', () => {
  it('сохраняет полный адрес защищённой страницы ровно до одного возврата', async () => {
    const { router } = await visit('/activity?from=link#favorites', { ...guest, ...catalog })
    await screen.findByText('Набор на проекты')
    expect(router.state.location.pathname).toBe('/projects/recruitment')
    expect(consumeReturnTo()).toBe('/activity?from=link#favorites')
    expect(consumeReturnTo()).toBeNull()
  })

  it('при успешном обмене сбрасывает старый кеш и открывает запрошенную страницу', async () => {
    saveReturnTo('/notification')
    sessionStorage.setItem('code_verifier', 'verifier')
    sessionStorage.setItem('oauth_state', 'one')
    queryClient.setQueryData(['previous'], 'old')
    const { requests, router } = await visit('/?code=ok&state=one', { ...home, 'POST /auth/login': null })
    expect(await screen.findByText('Приглашений пока нет')).toBeVisible()
    expect(router.state.location.pathname).toBe('/notification')
    expect(requests('POST /auth/login').map(r => r.body)).toEqual([{ code: 'ok', codeVerifier: 'verifier' }])
    expect(requests('GET /auth/status')).toHaveLength(0)
    expect(queryClient.getQueryData(['previous'])).toBeUndefined()
    expect(sessionStorage.getItem('code_verifier')).toBeNull()
  })

  it.each(['invalid', 'one'])('после неудачного обмена оставляет гостя без приватных данных, state = %s', async state => {
    sessionStorage.setItem('code_verifier', 'verifier')
    sessionStorage.setItem('oauth_state', 'one')
    const start = vi.spyOn(pkceService, 'startAuth').mockResolvedValue()
    const { requests, router } = await visit('/?code=reject&state=' + state, { ...catalog, 'POST /auth/login': failure(502) })
    expect(await screen.findByText('Набор на проекты')).toBeVisible()
    expect(router.state.location.pathname).toBe('/projects/recruitment')
    expect(start).not.toHaveBeenCalled()
    expect(requests('GET /users/me')).toHaveLength(0)
    expect(requests('POST /auth/login')).toHaveLength(state === 'invalid' ? 0 : 1)
    expect(useAuthStore.getState().status).toBe('unauthenticated')
  })

  it.each(['/manage#teams', '/moderation#projects'])('не пускает студента в %s', async path => {
    const { router } = await visit(path, home)
    expect(await screen.findByText('С возвращением, Иван!')).toBeVisible()
    expect(router.state.location.pathname).toBe('/')
  })

  it('снимает авторизацию после выхода в другой вкладке, оставляя публичный каталог', async () => {
    await visit('/notification', catalog)
    await screen.findByText('Приглашений пока нет')
    const draft = projectQueryKeys.draft()
    queryClient.setQueryData(draft, { data: { title: 'Черновик' } })
    queryClient.setQueryData(['tags'], ['Публичный тег'])
    act(() => { window.dispatchEvent(new StorageEvent('storage', { key: 'auth:logout_ts', newValue: '123' })) })
    expect(await screen.findByText('Набор на проекты')).toBeVisible()
    expect(queryClient.getQueryData(draft)).toBeUndefined()
    expect(queryClient.getQueryData(userKeys.me())).toBeUndefined()
    expect(queryClient.getQueryData(['tags'])).toEqual(['Публичный тег'])
    expect(usePreferencesStore.getState().preferredRoleType).toBeNull()
  })

  it.each(['auth:unauthorized', 'visibilitychange'])('закрывает приватные данные после %s', async event => {
    const { routes, requests } = await visit('/notification', catalog)
    await screen.findByText('Приглашений пока нет')
    expect(queryClient.getQueryData(userKeys.me())).toMatchObject({ id: '2' })
    queryClient.setQueryData(projectQueryKeys.draft(), { data: { title: 'Черновик' } })
    routes['GET /auth/status'] = failure(503)
    act(() => {
      if (event === 'visibilitychange') document.dispatchEvent(new Event(event))
      else window.dispatchEvent(new Event(event))
    })
    expect(await screen.findByText('Набор на проекты')).toBeVisible()
    expect(requests('GET /auth/status')).toHaveLength(event === 'visibilitychange' ? 2 : 1)
    expect(useAuthStore.getState().status).toBe('unauthenticated')
    expect(queryClient.getQueryData(userKeys.me())).toBeUndefined()
    expect(queryClient.getQueryData(projectQueryKeys.draft())).toBeUndefined()
    expect(usePreferencesStore.getState().preferredRoleType).toBeNull()
  })

  it('после события обновления сессии загружает профиль без повторного входа', async () => {
    const { requests } = await visit('/projects/recruitment', { ...guest, ...catalog })
    await screen.findByText('Набор на проекты')
    await waitFor(() => expect(useAuthStore.getState().status).toBe('unauthenticated'))
    expect(requests('GET /users/me')).toHaveLength(0)
    act(() => { window.dispatchEvent(new Event('auth:refreshed')) })
    await waitFor(() => expect(queryClient.getQueryData(userKeys.me())).toMatchObject({ id: '2' }))
    expect(useAuthStore.getState().status).toBe('authenticated')
    expect(requests('POST /auth/login')).toHaveLength(0)
  })

  it('повторно проверяет сессию при возвращении во вкладку и ограничивает частоту проверок', async () => {
    const { routes, requests } = await visit('/', home)
    await screen.findByText('С возвращением, Иван!')
    expect(queryClient.getQueryData(userKeys.me())).toMatchObject({ id: '2' })
    routes['GET /auth/status'] = { userID: 8 }
    routes['GET /users/me'] = { ...student, userId: 8, meta: { ...student.meta, firstName: 'Олег' } }
    act(() => {
      document.dispatchEvent(new Event('visibilitychange'))
      document.dispatchEvent(new Event('visibilitychange'))
    })
    expect(await screen.findByText('С возвращением, Олег!')).toBeVisible()
    expect(screen.queryByText('С возвращением, Иван!')).not.toBeInTheDocument()
    expect(queryClient.getQueryData(userKeys.me())).toMatchObject({ id: '8' })
    expect(requests('GET /auth/status')).toHaveLength(2)
  })

  it('убирает локальную сессию и оповещает вкладки даже при сбое выхода', async () => {
    backend({ 'POST /auth/logout': failure(500) })
    useAuthStore.getState().setStatus('authenticated')
    queryClient.setQueryData(userKeys.me(), { id: '2' })
    const { result } = renderHook(() => useLogout(), { wrapper: AppProvider })
    await act(async () => { await expect(result.current.mutateAsync()).rejects.toMatchObject({ status: 500 }) })
    expect(queryClient.getQueryData(userKeys.me())).toBeUndefined()
    expect(useAuthStore.getState()).toMatchObject({ status: 'unauthenticated', isLoggedOut: true })
    expect(Number(localStorage.getItem('auth:logout_ts'))).toBeGreaterThan(0)
  })

  it('при прямом переходе на вход запускает авторизацию один раз', async () => {
    const start = vi.spyOn(pkceService, 'startAuth').mockResolvedValue()
    await visit('/login', guest)
    await waitFor(() => expect(start).toHaveBeenCalledOnce())
  })

  it('предлагает выход с неизвестной страницы', async () => {
    const { user } = await visit('/other', home)
    await user.click(await screen.findByText('Вернуться на главную'))
    expect(await screen.findByText('С возвращением, Иван!')).toBeVisible()
  })
})

describe('Обновление сессии', () => {
  it.each([401, 403])('при %i от двух запросов один раз обновляет сессию и повторяет запросы', async status => {
    let fresh = false
    const read = () => fresh ? { ok: true } : failure(status, { code: 'AUTHORIZATION_FAILED' })
    const { requests } = backend({
      'GET /a': read, 'GET /b': read,
      'POST /auth/refresh': () => { fresh = true }
    })
    const results = await Promise.all([api.get<unknown>('/a'), api.get<unknown>('/b')])
    expect(results.map(r => r.data)).toEqual([{ ok: true }, { ok: true }])
    expect(requests('POST /auth/refresh')).toMatchObject([{ withCredentials: true }])
    expect(requests('GET /a')).toHaveLength(2)
    expect(requests('GET /b')).toHaveLength(2)
  })

  it.each([403, 422, 503])('различает завершённую сессию и временную ошибку %i', async status => {
    const { requests } = backend({ 'GET /a': failure(401), 'POST /auth/refresh': failure(status) })
    const loggedOut = vi.fn()
    window.addEventListener('auth:unauthorized', loggedOut)
    try {
      const results = await Promise.allSettled([api.get('/a'), api.get('/a')])
      expect(results.map(r => r.status)).toEqual(['rejected', 'rejected'])
      await expect(api.get('/a')).rejects.toMatchObject({ status: status === 503 ? 503 : 401 })
      expect(requests('POST /auth/refresh')).toHaveLength(status === 503 ? 2 : 1)
      expect(loggedOut).toHaveBeenCalledTimes(status === 503 ? 0 : 1)
    } finally {
      window.removeEventListener('auth:unauthorized', loggedOut)
    }
  })

  it('не обновляет сессию при отказе в правах и не зацикливается при повторном отказе', async () => {
    const { requests } = backend({
      'GET /private': failure(403, { code: 'INSUFFICIENT_PERMISSIONS' }),
      'GET /expired': failure(401), 'POST /auth/refresh': null
    })
    await expect(api.get('/private')).rejects.toMatchObject({ status: 403 })
    expect(requests('POST /auth/refresh')).toHaveLength(0)
    await expect(api.get('/expired')).rejects.toMatchObject({ status: 401 })
    expect(requests('POST /auth/refresh')).toHaveLength(1)
  })

  it('не повторяет отложенную запись после смены сессии', async () => {
    let finish!: () => void
    const pending = new Promise<void>(resolve => { finish = resolve })
    const { requests } = backend({
      'GET /a': failure(401), 'POST /write': failure(401), 'POST /auth/refresh': () => pending
    })
    const first = api.get('/a').catch(() => undefined)
    const write = api.post('/write', { value: 1 })
    await vi.waitFor(() => expect(requests('POST /auth/refresh')).toHaveLength(1))
    rejectAuthQueue()
    finish()
    await expect(write).rejects.toThrow('AUTH_SESSION_REPLACED')
    await first
    expect(requests('POST /write')).toHaveLength(1)
  })

  it('совмещает фоновое и ручное обновление, отключает таймер после размонтирования', async () => {
    vi.useFakeTimers()
    vi.stubEnv('VITE_AUTH_REFRESH_INTERVAL_MS', '1000')
    useAuthStore.getState().setStatus('authenticated')
    const { requests } = backend({ 'POST /auth/refresh': null })
    recordAuthSuccess()
    const { unmount } = renderHook(useProactiveTokenRefresh)
    document.dispatchEvent(new Event('visibilitychange'))
    expect(requests('POST /auth/refresh')).toHaveLength(0)
    vi.advanceTimersByTime(1000)
    await refreshSession()
    expect(requests('POST /auth/refresh')).toHaveLength(1)
    unmount()
    await vi.advanceTimersByTimeAsync(2000)
    expect(requests('POST /auth/refresh')).toHaveLength(1)
  })
})
