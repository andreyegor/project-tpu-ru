// @vitest-environment jsdom
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { failure, points, type Routes } from '@tpu/test-utils'
import { expect, it, vi } from 'vitest'
import { backend, browser } from './app'
import { AppProvider } from '@/app/providers'
import { TestMenu } from '@/features/test-menu'
import { userKeys } from '@/entities/user'
import { queryClient } from '@/shared/api'

function menu(routes: Routes) {
  browser()
  const transport = backend(routes)
  const user = userEvent.setup({ delay: null })
  render(<TestMenu />, { wrapper: AppProvider })
  return { ...transport, user }
}

it.fails('сворачивает панель и очищает только описание и навыки профиля', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const { user, requests } = menu({ 'PUT /users/me': failure(405), 'PATCH /users/me': null })
  queryClient.setQueryData(userKeys.me(), { id: '2' })
  queryClient.setQueryData(userKeys.user(2), { id: '2' })
  await user.click(screen.getByTitle('Свернуть'))
  expect(screen.queryByText('Очистить данные профиля')).toBeNull()
  await user.click(screen.getByTitle('Развернуть'))
  await user.click(screen.getByText('Очистить данные профиля'))
  expect(requests('PATCH /users/me').map(r => r.body)).toEqual([{ bio: '', skills: [] }])
  expect(await screen.findByText('Данные профиля успешно очищены')).toBeVisible()
  expect(queryClient.getQueryState(userKeys.me())?.isInvalidated).toBe(true)
  expect(queryClient.getQueryState(userKeys.user(2))?.isInvalidated).toBe(true)
})

it('после создания набора обновляет справочник, при отказе оставляет кеш', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const key = 'POST /projects/checkpoints'
  const { user, requests, routes } = menu({ [key]: failure(403) })
  queryClient.setQueryData(['checkpoints'], [points])
  const action = screen.getByText(/Создать чекпоинты/)
  await user.click(action)
  expect(await screen.findByText(/403 .*недостаточно прав/)).toBeVisible()
  expect(queryClient.getQueryState(['checkpoints'])?.isInvalidated).toBe(false)
  routes[key] = { checkpointId: 'group2' }
  await user.click(action)
  expect(await screen.findByText(/group2/)).toBeVisible()
  expect(queryClient.getQueryState(['checkpoints'])?.isInvalidated).toBe(true)
  expect(requests(key)[0].body).toMatchObject({
    checkpoints: [{ title: 'Старт набора' }, { title: 'Донабор' }, { title: 'Защита проекта' }]
  })
})

function seedRoutes(): Routes {
  let seq = 0
  return {
    'GET /role-types': [], 'POST /role-types': () => ({ roleTypeId: 'role' + ++seq }),
    'POST /skills': () => ({ skillId: 'skill' + ++seq }),
    'GET /tags': [], 'GET /tag-groups': [], 'POST /tag-groups': { groupId: 'group1' },
    'POST /tags': () => ({ tagId: 'tag' + ++seq }),
    'GET /platforms': [], 'POST /platforms': { platformId: 'p' },
    'GET /partners': { partners: [] }, 'POST /partners': () => ({ projectPartnerId: 'partner' + ++seq }),
    'GET /projects/checkpoints?offset=0&limit=10': [], 'POST /projects/checkpoints': { id: 'checkpoints' },
    'GET /projects?limit=5': { total: 0 }, 'POST /projects': () => ({ projectId: 'project' + ++seq })
  }
}

it('при заполнении пустой базы связывает проекты с созданными справочниками', async () => {
  const { user, requests } = menu(seedRoutes())
  await user.click(screen.getByText('Создать тестовые данные'))
  expect(await screen.findByText(/Тестовые проекты созданы/)).toBeVisible()
  expect(requests('POST /skills')[0].body).toMatchObject({ roleTypeId: 'role1' })
  expect(requests('POST /tags')[0].body).toMatchObject({ groupId: 'group1' })
  const created = requests('POST /projects')
  expect(created.length).toBeGreaterThan(0)
  for (const project of created) {
    const body = project.body as { partnerId: string, primaryTagId: string, roles: { roleTypeId: string }[] }
    expect(body.partnerId).toMatch(/^partner/)
    expect(body.primaryTagId).toMatch(/^tag/)
    expect(body.roles[0].roleTypeId).toMatch(/^role/)
    expect(body).toHaveProperty('checkpoints', 'checkpoints')
  }
})

it('пропускает существующие записи и показывает ошибки отдельных справочников', async () => {
  vi.spyOn(console, 'warn').mockImplementation(() => {})
  const { user, requests } = menu({
    ...seedRoutes(),
    'GET /role-types': { items: [{ id: 'existing', name: 'Frontend' }] },
    'GET /tags': [{ groupId: 'group', tags: [{ tagId: 'web', tagName: 'Веб-разработка' }] }],
    'GET /partners': { partners: [{ id: 'bank', name: 'Т-Банк' }] },
    'GET /platforms': [{ platforms: [{ name: 'GitHub' }] }],
    'GET /projects/checkpoints?offset=0&limit=10': { checkpoints: [points] },
    'GET /projects?limit=5': { total: 5 },
    'POST /tags': failure(409, { code: 'DUPLICATE', msg: 'Дубликат' }),
    'POST /platforms': failure(500, { message: 'Сбой' })
  })
  await user.click(screen.getByText('Создать тестовые данные'))
  const status = await screen.findByText(/Ошибки создания тегов/)
  expect(status).toHaveTextContent('[DUPLICATE] Дубликат')
  expect(status).toHaveTextContent('Сбой')
  expect(requests('POST /role-types').map(r => r.body)).not.toContainEqual({ name: 'Frontend' })
  expect(requests('POST /skills')[0].body).toMatchObject({ roleTypeId: 'existing' })
  expect(requests('POST /platforms').map(r => r.body)).not.toContainEqual(expect.objectContaining({ name: 'GitHub' }))
  expect(requests('POST /projects/checkpoints')).toHaveLength(0)
  expect(requests('POST /projects')).toHaveLength(0)
})
