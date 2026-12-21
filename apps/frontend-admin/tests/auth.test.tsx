// @vitest-environment jsdom
/// <reference types="node" />
import { webcrypto } from 'node:crypto'
import { screen } from '@testing-library/react'
import { admin, failure } from '@tpu/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { backend, complaint, dashboard, visit } from './app'
import { pkceService } from '@/features/auth'
import { useAuthStore, userKeys } from '@/entities/user'
import { api, queryClient, setOnUnauthorizedHandler } from '@/shared'

const login = 'Вход в панель управления'

describe('Проверка прав', () => {
  it.each(['Admin', 'Roop', 'Moderator', 'Curator'])('пускает %s и загружает профиль один раз', async role => {
    const { requests } = await visit('/', { ...dashboard, 'GET /users/me': { ...admin, roles: { [role]: {} } } })
    expect(await screen.findByTitle('Иванова Анна')).toBeVisible()
    expect(screen.getByRole('heading', { name: 'Главная' })).toBeVisible()
    expect(requests('GET /users/me')).toHaveLength(1)
  })

  it('показывает сводку по статусам, считает открытые жалобы и запоминает тему', async () => {
    const { user } = await visit('/', {
      'GET /projects': ({ params }) => ({ total: params.status === 'Pending' ? 7 : 12 }),
      'GET /moderation/complaints': { items: [complaint, { ...complaint, status: 'Rejected' }], total: 2 }
    })
    expect(await screen.findByRole('link', { name: /На модерации\s*7/ })).toHaveAttribute('href', '/projects?status=pending')
    expect(screen.getByRole('link', { name: /Набор открыт\s*12/ })).toBeVisible()
    expect(screen.getByRole('link', { name: /Открытые жалобы\s*1/ })).toBeVisible()
    await user.click(screen.getByTitle('Светлая тема'))
    expect(document.documentElement).toHaveClass('theme-light')
    await user.click(screen.getByTitle('Тёмная тема'))
    expect(localStorage.getItem('tpu-admin-theme')).toBe('dark')
  })

  it('выводит ошибку профиля и разрешает повторную загрузку', async () => {
    const { user, routes } = await visit('/', { ...dashboard, 'GET /users/me': failure(503) })
    expect(screen.getByText('Проверяем авторизацию...')).toBeVisible()
    expect(await screen.findByText('Ошибка проверки доступа')).toBeVisible()
    routes['GET /users/me'] = admin
    await user.click(screen.getByText('Повторить'))
    expect(await screen.findByText('Теги')).toBeVisible()
  })

  it('закрывает панель для обычного пользователя и очищает кеш даже при ошибке выхода', async () => {
    const { user } = await visit('/projects', {
      'GET /users/me': { ...admin, roles: { Student: {} } },
      'POST /auth/logout': failure(500)
    })
    expect(await screen.findByText('Доступ ограничен')).toBeVisible()
    await user.click(screen.getByText('Выйти из аккаунта'))
    expect(await screen.findByText(login)).toBeVisible()
    expect(queryClient.getQueryData(userKeys.me())).toBeUndefined()
    expect(useAuthStore.getState()).toMatchObject({ isLoggedOut: true, status: 'unauthenticated' })
  })

  it('не обновляет гостевую сессию и позволяет повторить вход после ошибки конфигурации', async () => {
    vi.stubEnv('VITE_TPU_OAUTH_CLIENT_ID', '')
    const error = vi.spyOn(console, 'error').mockImplementation(() => {})
    const { user, calls } = await visit('/users', { 'GET /auth/status': failure(401) })
    await user.click(await screen.findByText('Войти через ТПУ'))
    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось открыть страницу входа')
    expect(screen.getByText('Войти через ТПУ')).toBeEnabled()
    expect(error).toHaveBeenCalledWith(expect.stringContaining('авторизацию'), expect.any(Error))
    expect(calls.map(c => c.key)).toEqual(['GET /auth/status'])
  })

  it('возвращает с неизвестного маршрута на главную', async () => {
    const { user } = await visit('/missing', dashboard)
    expect(screen.getByText('404')).toBeVisible()
    await user.click(screen.getByText('На главную'))
    expect(await screen.findByText('Модерация проектов')).toBeVisible()
  })
})

describe('Одноразовый обмен кодом', () => {
  it('передаёт в обмен исходный verifier и удаляет локальное состояние', async () => {
    vi.stubGlobal('crypto', webcrypto)
    const { challenge, state } = await pkceService.prepareAuth()
    expect(challenge).toMatch(/^[a-zA-Z0-9_-]{43}$/)
    const codeVerifier = sessionStorage.getItem('code_verifier')
    const { requests } = await visit('/?code=ok&state=' + state, { ...dashboard, 'POST /auth/login': null })
    expect(await screen.findByText('Модерация проектов')).toBeVisible()
    expect(requests('POST /auth/login').map(r => r.body)).toEqual([{ code: 'ok', codeVerifier }])
    expect(requests('GET /auth/status')).toHaveLength(0)
    expect(pkceService.parseCallback('?code=ok&state=' + state)).toBeNull()
  })

  it.each(['wrong', 'correct'])('возвращает на вход при ошибке обмена, state = %s', async state => {
    sessionStorage.setItem('code_verifier', 'one-use')
    sessionStorage.setItem('oauth_state', 'correct')
    const { requests } = await visit('/?code=test&state=' + state, { 'POST /auth/login': failure(401) })
    expect(await screen.findByText(login)).toBeVisible()
    expect(requests('POST /auth/login')).toHaveLength(state === 'correct' ? 1 : 0)
    expect(sessionStorage.getItem('oauth_state')).toBeNull()
    expect(sessionStorage.getItem('code_verifier')).toBeNull()
  })
})

describe('Очередь обновления сессии', () => {
  it.each([true, false])('обновляет сессию один раз для параллельных запросов, успех = %s', async ok => {
    let renewed = false
    const unauthorized = vi.fn()
    setOnUnauthorizedHandler(unauthorized)
    const read = () => renewed ? { value: 5 } : failure(401)
    const { requests } = backend({
      'GET /a': read, 'GET /b': read,
      'POST /auth/refresh': () => {
        renewed = ok
        return ok ? null : failure(401)
      }
    })
    try {
      const results = await Promise.allSettled([api.get('/a'), api.get('/b')])
      expect(results.map(r => r.status)).toEqual(ok ? ['fulfilled', 'fulfilled'] : ['rejected', 'rejected'])
      expect(requests('POST /auth/refresh')).toMatchObject([{ withCredentials: true }])
      expect(requests('GET /a')).toHaveLength(ok ? 2 : 1)
      expect(requests('GET /b')).toHaveLength(ok ? 2 : 1)
      expect(unauthorized).toHaveBeenCalledTimes(ok ? 0 : 1)
    } finally {
      setOnUnauthorizedHandler(null)
    }
  })

  it('прекращает попытки после повторного 401', async () => {
    const { requests } = backend({ 'GET /a': failure(401), 'POST /auth/refresh': null })
    await expect(api.get('/a')).rejects.toMatchObject({ status: 401 })
    expect(requests('POST /auth/refresh')).toHaveLength(1)
  })
})

it('отправляет пользователя на авторизацию с текущим адресом возврата, состоянием и challenge без verifier', async () => {
  const assign = vi.fn<(url: string) => void>()
  vi.stubGlobal('crypto', webcrypto)
  vi.stubEnv('VITE_TPU_OAUTH_CLIENT_ID', 'admin test')
  vi.stubGlobal('window', { location: { origin: 'https://admin.example.org', assign } })
  try {
    await pkceService.startAuth()
    expect(assign).toHaveBeenCalledOnce()
    const { searchParams } = new URL(assign.mock.calls[0][0])
    expect(searchParams.get('redirect_uri')).toBe('https://admin.example.org')
    expect(searchParams.get('client_id')).toBe('admin test')
    expect(searchParams.get('response_type')).toBe('code')
    expect(searchParams.get('state')).toBe(sessionStorage.getItem('oauth_state'))
    expect(searchParams.get('code_challenge_method')).toBe('S256')
    expect(searchParams.get('code_challenge')).toMatch(/^[a-zA-Z0-9_-]{43}$/)
    expect(searchParams.has('code_verifier')).toBe(false)
    expect(sessionStorage.getItem('code_verifier')).toHaveLength(64)
  } finally {
    vi.unstubAllGlobals()
  }
})
