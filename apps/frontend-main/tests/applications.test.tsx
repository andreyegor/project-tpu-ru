// @vitest-environment jsdom
import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import { failure, role, student, studentCard, type Routes } from '@tpu/test-utils'
import { expect, it, vi } from 'vitest'
import { application, available, catalog, guest, mentor, projectDetails, study, visit } from './app'
import { pkceService } from '@/features/auth'

const path = '/projects/project1'
const pending = (items: typeof application[]): Routes => ({
  'GET /applications': ({ params }) => params.type === 'Invitation'
    ? { applications: [], total: 0 }
    : { applications: items, total: items.length }
})

it('открывает карточку с клавиатуры, показывает команду и возвращает в каталог', async () => {
  const { user, router } = await visit('/projects/recruitment', {
    ...catalog, ...projectDetails,
    'GET /projects/project1': study, 'GET /projects/project1/team': [studentCard]
  })
  const card = (await screen.findByText(study.meta.title)).closest('[role=button]')!
  fireEvent.keyDown(card, { key: 'Enter' })
  expect(await screen.findByText('Иван Петров')).toBeVisible()
  expect(await screen.findByText('Орлова Мария')).toBeVisible()
  expect(screen.getByText('Найти аудиторию')).toBeVisible()
  expect(screen.queryByText('Откликнуться')).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: /Назад/ }))
  await screen.findByText('Набор на проекты')
  expect(router.state.location.pathname).toBe('/projects/recruitment')
})

it('копирует ссылку на проект и отдельно его ID', async () => {
  const { user } = await visit(path, projectDetails)
  const copy = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue()
  await user.click(await screen.findByText('Поделиться проектом'))
  expect(copy).toHaveBeenCalledWith(window.location.href)
  await user.click(screen.getByLabelText('Дополнительно'))
  await user.click(await screen.findByRole('button', { name: 'Скопировать ID' }))
  expect(copy).toHaveBeenLastCalledWith(study.id)
})

it('не отправляет отклик гостя и предлагает авторизоваться', async () => {
  const start = vi.spyOn(pkceService, 'startAuth').mockResolvedValue()
  const { user, requests } = await visit(path, { ...projectDetails, ...guest })
  await user.hover(await screen.findByText('Откликнуться'))
  await user.click(await screen.findByText('Войти в аккаунт'))
  await waitFor(() => expect(start).toHaveBeenCalledOnce())
  expect(requests('POST /applications')).toHaveLength(0)
})

it('исключает снятый выбор и позволяет отправить не более двух заявок в один проект', async () => {
  const roles = ['Аналитик', 'Разработчик', 'Тестировщик'].map((name, i) => ({
    ...role, roleId: String(i), roleType: { name, id: String(i) }, places: [], skills: []
  }))
  const { user, requests } = await visit(path, {
    ...projectDetails, 'GET /projects/project1': { ...study, roles },
    'POST /applications': { applicationId: 'new' }
  })
  const select = (name: string) => user.click(screen.getByText(name))
  await screen.findByText('Аналитик')
  await select('Аналитик')
  await select('Аналитик')
  await select('Разработчик')
  await select('Тестировщик')
  await select('Аналитик')
  await user.click(screen.getByText('Откликнуться'))
  await waitFor(() => expect(requests('POST /applications').map(r => r.body)).toEqual([
    { roleId: '1', type: 'Application' }, { roleId: '2', type: 'Application' }
  ]))
})

it('отправляет заявку, перечитывает её и разрешает отмену', async () => {
  const { user, requests, routes } = await visit(path, {
    ...projectDetails, 'POST /applications': { applicationId: 'app1' },
    'POST /applications/app1/status/cancelled': null
  })
  await user.click(await screen.findByText('Разработчик'))
  Object.assign(routes, pending([application]))
  await user.click(screen.getByText('Откликнуться'))
  const cancel = await screen.findByText('Отменить отклик')
  expect(requests('POST /applications')).toMatchObject([{ body: { roleId: role.roleId, type: 'Application' } }])
  Object.assign(routes, pending([]))
  await user.click(cancel)
  expect(await screen.findByText('Откликнуться')).toBeVisible()
  expect(requests('POST /applications/app1/status/cancelled')).toHaveLength(1)
})

it.each<{ reason: string, routes: Routes }>([
  { reason: 'Лимит откликов исчерпан (5 из 5)', routes: pending(Array.from({ length: 5 }, (_, i) =>
    ({ ...application, applicationID: 'other' + i, roleID: String(i), projectID: 'other' }))) },
  { reason: 'У вас уже есть активный проект', routes: { 'GET /me/projects/participating': {
    hits: [{ ...study, id: 'other', status: 'InProgress' }], total: 1
  } } },
  { reason: 'Отклик доступен только для 1–2 курсов', routes: { 'GET /users/me': {
    ...student, roles: { Student: { ...student.roles.Student, course: '3' } }
  } } },
  { reason: 'Вы руководитель этого проекта', routes: { 'GET /users/me': mentor } }
])('объясняет недоступность отклика — $reason', async ({ reason, routes }) => {
  await visit(path, { ...projectDetails, ...routes })
  expect(await screen.findByText(reason)).toBeVisible()
  expect(screen.queryByText('Откликнуться')).not.toBeInTheDocument()
})

it('показывает ошибку отсутствующего проекта', async () => {
  await visit(path, { 'GET /projects/project1': failure(404) })
  expect(await screen.findByText('Проект не найден')).toBeVisible()
})

it('на мобильном экране даёт снять отдельный отклик и повторить запрос после ошибки', async () => {
  const key = 'POST /applications/app1/status/cancelled'
  const { user, requests, routes } = await visit(path, {
    ...projectDetails, ...pending([application]), 'GET /me/projects/applied': { total: 0, hits: [] }, [key]: failure(409)
  }, 375)
  await user.click(await screen.findByText('Посмотреть'))
  await user.click(screen.getByText('Отменить'))
  expect(await screen.findByText(/Не удалось отменить заявку/)).toBeVisible()
  routes[key] = null
  Object.assign(routes, pending([]))
  await user.click(screen.getByText('Отменить'))
  expect(await screen.findByText('Выбрать компетенцию')).toBeVisible()
  expect(requests(key)).toHaveLength(2)
  await user.click(screen.getByText('Трек и команда'))
  expect(await screen.findByText('Орлова Мария')).toBeVisible()
})

it.each([
  ['Принять', 'approved', 'Приглашение принято'],
  ['Отклонить', 'rejected', 'Приглашение отклонено']
])('%s приглашение из уведомлений', async (action, status, message) => {
  const invite = { ...application, applicationType: 'Invitation' }
  const key = 'POST /applications/app1/status/' + status
  const { requests, user, routes } = await visit('/notification', {
    ...projectDetails, 'GET /applications': { applications: [invite], total: 1 }, [key]: null
  })
  expect(await screen.findByText(/Мария О. приглашает/)).toBeVisible()
  routes['GET /applications'] = { applications: [{ ...invite, status }], total: 1 }
  await user.click(screen.getByText(action))
  expect(await screen.findByText(message)).toBeVisible()
  expect(requests(key)).toHaveLength(1)
  expect(screen.queryByText('Принять')).not.toBeInTheDocument()
})

it('не отправляет встречное решение до ответа сервера и даёт повторить принятие приглашения после ошибки', async () => {
  const invite = { ...application, applicationType: 'Invitation' }
  const key = 'POST /applications/app1/status/approved'
  let finish!: () => void
  const pending = new Promise<void>(resolve => { finish = resolve })
  const { requests, user, routes } = await visit('/notification', {
    ...projectDetails, 'GET /applications': { applications: [invite], total: 1 },
    [key]: async () => { await pending; return failure(503) }
  })
  const accept = await screen.findByRole('button', { name: 'Принять' })
  const decline = screen.getByRole('button', { name: 'Отклонить' })
  await user.click(accept)
  await waitFor(() => expect(decline).toBeDisabled())
  expect(accept).toBeDisabled()
  await user.click(decline)
  expect(requests('POST /applications/app1/status/rejected')).toHaveLength(0)
  await act(async () => { finish(); await pending })
  await waitFor(() => expect(accept).toBeEnabled())
  expect(screen.queryByText('Приглашение принято')).not.toBeInTheDocument()
  routes[key] = null
  routes['GET /applications'] = { applications: [{ ...invite, status: 'Approved' }], total: 1 }
  await user.click(accept)
  expect(await screen.findByText('Приглашение принято')).toBeVisible()
  expect(requests(key)).toHaveLength(2)
})

it.each(['проект', 'профиль наставника'])('открывает %s из приглашения без изменения статуса', async destination => {
  const { user, router, requests } = await visit('/notification', {
    ...projectDetails, ...catalog, 'GET /skills': [], 'GET /users/1': { ...mentor, profilePicture: '/mentor.svg' },
    'GET /applications': { applications: [{ ...application, applicationType: 'Invitation' }], total: 1 }
  })
  await screen.findByText(/Мария О. приглашает/)
  if (destination === 'проект') {
    await user.click(screen.getByText(study.meta.title))
    expect(await screen.findByText('Поделиться проектом')).toBeVisible()
    expect(router.state.location.pathname).toBe(path)
  } else {
    await user.click(screen.getAllByRole('img').find(img => img.getAttribute('src') === '/mentor.svg')!)
    expect(await screen.findByText('Орлова')).toBeVisible()
    expect(router.state.location.pathname).toBe('/profile/1')
  }
  expect(requests('POST /applications/app1/status/approved')).toHaveLength(0)
  expect(requests('POST /applications/app1/status/rejected')).toHaveLength(0)
})

it('при закрытом приглашении показывает только итог', async () => {
  await visit('/notification', {
    ...projectDetails, 'GET /applications': {
      applications: [{ ...application, applicationType: 'Invitation', status: 'Closed' }], total: 1
    }
  })
  expect(await screen.findByText('Приглашение больше недоступно')).toBeVisible()
  expect(screen.queryByText('Принять')).not.toBeInTheDocument()
})

const mobile = { ...projectDetails, 'GET /me/projects/applied': { hits: [], total: 0 } }

it.each<{ name: string, routes: Routes, action: string }>([
  { name: 'гостя', routes: guest, action: 'Войти в аккаунт' },
  { name: 'студента без профиля', routes: { 'GET /users/me': { ...student, meta: studentCard.meta } }, action: 'Перейти к заполнению' }
])('объясняет недоступность мобильного отклика для $name', async ({ routes, action }) => {
  const { user, requests } = await visit(path, { ...mobile, ...routes }, 390)
  if (routes['GET /users/me']) {
    await screen.findByText('Заполнить позже')
    await user.keyboard('{Escape}')
  }
  await user.click(await screen.findByText('Выбрать компетенцию'))
  expect(await screen.findByText(action)).toBeVisible()
  expect(requests('POST /applications')).toHaveLength(0)
})

it('открывает список компетенций и отправляет выбранную заявку с телефона', async () => {
  const { user, requests, routes } = await visit(path, {
    ...mobile, 'POST /applications': { applicationId: 'app1' }
  }, 390)
  await user.click(await screen.findByText('Выбрать компетенцию'))
  await user.click(await screen.findByText('Разработчик'))
  Object.assign(routes, pending([application]))
  await user.click(screen.getByText('Откликнуться'))
  expect(await screen.findByText('Вы откликнулись')).toBeInTheDocument()
  expect(requests('POST /applications')[0].body).toEqual({ roleId: role.roleId, type: 'Application' })
})

it.each(['InProgress', 'Completed'])('показывает участнику часы проекта %s и позволяет скопировать ссылку с телефона', async status => {
  const { user } = await visit(path, {
    ...projectDetails,
    'GET /projects/project1': { ...study, status }, 'GET /projects/project1/team': [studentCard],
    'GET /projects/project1/sprints': [], 'GET /projects/project1/timesheet/summary': { projectId: study.id, students: [] }
  }, 390)
  await user.click(await screen.findByLabelText('Поделиться'))
  expect(await navigator.clipboard.readText()).toBe(window.location.href)
  await user.click(screen.getByLabelText('Дополнительно'))
  await user.click(await screen.findByText('Скопировать ID'))
  expect(await navigator.clipboard.readText()).toBe(study.id)
  await user.click(screen.getByLabelText('Поделиться проектом'))
  expect(await navigator.clipboard.readText()).toBe(window.location.href)
  await user.click(screen.getByText('Наверх'))
  await user.click(screen.getByText('Смотреть баллы'))
  expect(await screen.findByText('Спринтов пока нет')).toBeVisible()
})

it.each([
  ['Recruiting', 'Управление командой', '#teams'],
  ['InProgress', 'Оценить команду', '#grades']
])('даёт наставнику перейти из карточки в раздел «%s — %s»', async (status, action, hash) => {
  const { user, router } = await visit(path, {
    ...projectDetails, 'GET /projects/project1': { ...available, status }, 'GET /users/me': mentor,
    'GET /me/projects/managed': { hits: [], total: 0 }
  }, 390)
  await user.click(await screen.findByText(action))
  await waitFor(() => expect(router.state.location.hash).toBe(hash))
  expect(router.state.location.pathname).toBe('/manage')
})

it('не отправляет встречный запрос избранного из мобильной панели', async () => {
  let finish!: () => void
  const pendingLike = new Promise<void>(resolve => { finish = resolve })
  const { user, requests } = await visit(path, {
    ...mobile, 'POST /projects/project1/like': () => pendingLike, 'DELETE /projects/project1/like': null
  }, 390)
  await user.click(await screen.findByLabelText('В избранное'))
  const remove = await screen.findByLabelText('Убрать из избранного')
  expect(remove).toBeDisabled()
  await user.click(remove)
  await act(async () => { finish(); await pendingLike })
  await waitFor(() => expect(remove).toBeEnabled())
  expect(requests('POST /projects/project1/like')).toHaveLength(1)
  expect(requests('DELETE /projects/project1/like')).toHaveLength(0)
})

it.each([390, 1280])('показывает в карточке ресурсы и пропускает только веб-ссылки при ширине %i', async width => {
  const { user } = await visit(path, {
    ...mobile,
    'GET /projects/project1': {
      ...study,
      type: 'Real',
      repository: [{ platformId: 'repo', name: 'Код', url: 'https://code.example.org/r' }],
      taskTracker: [{ platformId: 'tasks', name: 'Задачи', url: 'https://tracker.example.org/1' }],
      otherPlatforms: [{ platformId: 'other', name: 'Файлы', url: 'ftp://example.org/f' }],
      prdMeta: {
        ...study.prdMeta, productVision: 'Единая карта', businessGoal: 'Сокращение затрат',
        audience: [{ title: 'Гости', description: 'Посетители ТПУ', minAge: 18, maxAge: 65 }],
        functional: ['Маршрут'], nonFunctional: ['Быстрая загрузка'],
        problemStatement: 'Сложно найти аудиторию', businessMetrics: ['Число пользователей'],
        projectPlan: ['Опросы', 'Публикация']
      }
    },
    'GET /platforms': [{ category: 'Repository', platforms: [{ platformId: 'repo', name: 'Git' }] }],
    'GET /projects/project1/team': [studentCard]
  }, width)
  expect(await screen.findByText('Единая карта')).toBeVisible()
  expect(screen.getByText('Сокращение затрат')).toBeVisible()
  if (width === 390) await user.click(screen.getByText('Трек и команда'))
  await screen.findByText('Репозиторий')
  const links = Array.from(document.querySelectorAll('a[target="_blank"]'))
  expect(links.map(link => link.getAttribute('href'))).toEqual([
    'https://code.example.org/r', 'https://tracker.example.org/1', null
  ])
  expect(links[0]).toHaveAttribute('rel', 'noopener noreferrer')
})

it('синхронизирует прокрутку колонки менеджера и команды без повторного сдвига', async () => {
  await visit(path, projectDetails)
  const left = (await screen.findByText('Орлова Мария')).closest('aside')!
  const right = screen.getByText('Статус:').closest('aside')!
  fireEvent.scroll(left, { target: { scrollTop: 140 } })
  expect(right.scrollTop).toBe(140)
  fireEvent.scroll(right)
  fireEvent.scroll(right, { target: { scrollTop: 60 } })
  expect(left.scrollTop).toBe(60)
  fireEvent.scroll(left)
  fireEvent.scroll(left, { target: { scrollTop: 0 } })
  expect(right.scrollTop).toBe(0)
})

const pair = [role, { ...role, roleId: 'qa', roleType: { name: 'Тестировщик', id: 'qa' } }]
  .map(item => ({ ...item, places: [] }))

it('при четырёх ожидающих заявках позволяет выбрать только одно свободное место', async () => {
  const others = Array.from({ length: 4 }, (_, i) => ({
    ...application, applicationID: 'other' + i, roleID: 'outside' + i, projectID: 'external' + i
  }))
  const { requests, user } = await visit(path, {
    ...projectDetails, ...pending(others), 'GET /projects/project1': { ...study, roles: pair },
    'POST /applications': { applicationId: 'fifth' }
  })
  await user.click(await screen.findByText('Разработчик'))
  await user.click(screen.getByText('Тестировщик'))
  const submit = screen.getByText('Откликнуться')
  await user.hover(submit)
  expect(await screen.findByText('Можно отправить ещё 1 отклик')).toBeVisible()
  await user.click(submit)
  await waitFor(() => expect(requests('POST /applications').map(r => r.body)).toEqual([
    { roleId: role.roleId, type: 'Application' }
  ]))
})

it('после частичного отказа не повторяет успешно созданную заявку и перечитывает список', async () => {
  const error = vi.spyOn(console, 'error').mockImplementation(() => {})
  const { user, requests, routes } = await visit(path, {
    ...projectDetails, 'GET /projects/project1': { ...study, roles: pair },
    'POST /applications': ({ body }) => (body as { roleId: string }).roleId === 'qa'
      ? failure(409) : { applicationId: application.applicationID }
  })
  await user.click(await screen.findByText('Разработчик'))
  await user.click(screen.getByText('Тестировщик'))
  Object.assign(routes, pending([application]))
  await user.click(screen.getByText('Откликнуться'))
  expect(await screen.findByText('Отменить отклик')).toBeVisible()
  await waitFor(() => expect(error).toHaveBeenCalledWith('Failed to create applications', 1))
  expect(requests('POST /applications').map(r => r.body)).toEqual([
    { roleId: role.roleId, type: 'Application' }, { roleId: 'qa', type: 'Application' }
  ])
})

it('после частичной отмены повторяет только оставшуюся заявку', async () => {
  const error = vi.spyOn(console, 'error').mockImplementation(() => {})
  const other = { ...application, roleID: 'qa', applicationID: 'app2' }
  const first = 'POST /applications/app1/status/cancelled'
  const second = 'POST /applications/app2/status/cancelled'
  const { user, requests, routes } = await visit(path, {
    ...projectDetails, ...pending([application, other]),
    'GET /projects/project1': { ...study, roles: pair }, [first]: null, [second]: failure(409)
  })
  const cancel = await screen.findByText('Отменить отклик')
  Object.assign(routes, pending([other]))
  await user.click(cancel)
  await waitFor(() => expect(error).toHaveBeenCalledWith('Failed to cancel applications', 1))
  Object.assign(routes, pending([]), { [second]: null })
  await user.click(await screen.findByText('Отменить отклик'))
  expect(await screen.findByText('Откликнуться')).toBeVisible()
  expect(requests(first)).toHaveLength(1)
  expect(requests(second)).toHaveLength(2)
})

it('предлагает заполнить профиль вместо отправки отклика с неполными данными', async () => {
  const { user, router, requests } = await visit(path, {
    ...projectDetails, 'GET /users/me': { ...student, meta: studentCard.meta },
    'GET /skills': [], 'GET /role-types': []
  })
  await screen.findByText('Заполнить позже')
  await user.keyboard('{Escape}')
  await user.hover(await screen.findByText('Откликнуться'))
  await user.click(await screen.findByText('Перейти к заполнению'))
  expect(await screen.findByText('Обо мне')).toBeVisible()
  expect(router.state.location.pathname).toBe('/profile')
  expect(requests('POST /applications')).toHaveLength(0)
})
