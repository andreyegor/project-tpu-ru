// @vitest-environment jsdom
import { act, renderHook, screen, waitFor } from '@testing-library/react'
import { expect, it } from 'vitest'
import { failure, student, studentCard, type Routes } from '@tpu/test-utils'
import { application, available, backend, emptyProjects, mentor, projectDetails, study, visit } from './app'
import { AppProvider } from '@/app/providers'
import { useModerationComplaints, useResolveComplaint } from '@/entities/complaint'
import { createCheckpointGroup, editCheckpointGroup, getCheckpointGroups, removeCheckpointGroup } from '@/entities/checkpoint'

const moderation = {
  'GET /users/me': { ...mentor, roles: { Moderator: {} } },
  'GET /projects': { hits: [{ ...study, status: 'Pending' }], total: 1 },
  'GET /projects/project1/review': {}
}

it('публикует проект из очереди модератора и запрашивает следующий', async () => {
  const key = 'POST /projects/project1/status/Recruiting'
  const { user, requests, routes } = await visit('/moderation#projects', { ...moderation, [key]: null })
  const publish = await screen.findByText('Опубликовать проект')
  expect(requests('GET /projects')[0].params).toMatchObject({ status: ['Pending'] })
  expect(screen.getByText('Знание JS')).toBeInTheDocument()
  routes['GET /projects'] = emptyProjects
  await user.click(publish)
  expect(await screen.findByText('Нет проектов на модерации')).toBeVisible()
  expect(requests(key).map(r => r.body)).toEqual([{}])
})

it.each([
  ['Отклонить проект полностью', 'Отклонить проект', /Нарушения правил/, 'Rejected'],
  ['Отправить на доработку', 'Отправить на доработку', /Замечания по оформлению/, 'NeedsRework']
] as const)('требует причину для решения «%s»', async (action, submit, hint, status) => {
  const key = 'POST /projects/project1/status/' + status
  const { user, requests, routes } = await visit('/moderation#projects', { ...moderation, [key]: null })
  await user.click(await screen.findByText(action))
  const field = await screen.findByPlaceholderText(hint)
  const confirm = screen.getAllByText(submit).at(-1)!
  await user.click(field)
  await user.paste('  ')
  await user.click(confirm)
  expect(requests(key)).toHaveLength(0)
  await user.clear(field)
  await user.click(field)
  await user.paste('Уточните требования к команде')
  routes['GET /projects'] = emptyProjects
  await user.click(confirm)
  expect(await screen.findByText('Нет проектов на модерации')).toBeVisible()
  expect(requests(key).map(r => r.body)).toEqual([{ comment: 'Уточните требования к команде' }])
})

const managed = {
  ...projectDetails,
  'GET /users/me': mentor,
  'GET /me/projects/managed': { hits: [available], total: 1 },
  'GET /projects': { hits: [available], total: 1 }
}

it('архивирует проект только после подтверждения наставником', async () => {
  const key = 'POST /projects/project1/status/NotImplemented'
  const { user, requests, routes } = await visit('/manage#projects', { ...managed, [key]: null })
  const archive = await screen.findByRole('button', { name: 'Архивировать проект' })
  await user.click(archive)
  await user.click(await screen.findByText('Нет'))
  expect(requests(key)).toHaveLength(0)
  await user.click(archive)
  routes['GET /me/projects/managed'] = emptyProjects
  await user.click(await screen.findByText('Да'))
  await waitFor(() => expect(requests(key)).toHaveLength(1))
  expect(screen.queryByText('Архивировать проект?')).toBeNull()
})

const candidates = (type = 'Application'): Routes => ({
  ...managed,
  'GET /applications': ({ params }) => params.mode === 'AsOwner'
    ? { applications: [{ ...application, applicationType: type }], total: 1 }
    : { applications: [], total: 0 }
})

it.each([
  ['Принять', 'approved', 'Application'],
  ['Отклонить', 'rejected', 'Application'],
  ['Отменить', 'cancelled', 'Invitation']
])('действие «%s» обновляет отклик и состав команды', async (label, status, type) => {
  const key = 'POST /applications/app1/status/' + status
  const { user, requests, routes } = await visit('/manage#teams', { ...candidates(type), [key]: null })
  if (type === 'Application') {
    await user.click(await screen.findByLabelText('Развернуть отклики'))
    expect(await screen.findByText('Иван Петров')).toBeInTheDocument()
  }
  const action = await screen.findByText(label)
  routes['GET /applications'] = { applications: [], total: 0 }
  if (status === 'approved') {
    routes['GET /me/projects/managed'] = { hits: [study], total: 1 }
    routes['GET /projects/project1/team'] = [studentCard]
  }
  await user.click(action)
  await waitFor(() => expect(requests('GET /projects/project1/team').length).toBeGreaterThan(1))
  expect(requests(key)).toHaveLength(1)
  expect(await screen.findByText(status === 'approved' ? 'Требуемые навыки' : 'Пригласить пользователя')).toBeVisible()
})

it('сохраняет отклик при отказе сервера и допускает повторную попытку', async () => {
  const key = 'POST /applications/app1/status/approved'
  const { user, requests, routes } = await visit('/manage#teams', { ...candidates(), [key]: failure(409) }, 390)
  await user.click(await screen.findByLabelText('Развернуть отклики'))
  await screen.findByText('Иван Петров')
  const accept = screen.getByText('Принять')
  await user.click(accept)
  await waitFor(() => expect(requests(key)).toHaveLength(1))
  await waitFor(() => expect(accept.closest('button')).toBeEnabled())
  expect(requests('GET /projects/project1/team')).toHaveLength(1)
  routes[key] = null
  routes['GET /applications'] = { applications: [], total: 0 }
  await user.click(accept)
  await waitFor(() => expect(requests(key)).toHaveLength(2))
  await waitFor(() => expect(screen.queryByText('Принять')).toBeNull())
})

it('передаёт идентификаторы студента и компетенции при приглашении из поиска', async () => {
  const { user, requests } = await visit('/manage#teams', {
    ...managed, 'GET /users': { users: [studentCard], total: 1 }, 'POST /applications': null
  })
  await user.click(await screen.findByText('Пригласить пользователя'))
  await user.type(await screen.findByPlaceholderText(/Введите имя/), 'Иван')
  await user.click(await screen.findByText('Пригласить'))
  await waitFor(() => expect(requests('POST /applications')).toHaveLength(1))
  expect(requests('POST /applications')[0].body).toEqual({ type: 'Invitation', studentId: 2, roleId: 'dev-role' })
})

const fullTeam = {
  ...managed,
  'GET /me/projects/managed': { hits: [study], total: 1 },
  'GET /projects/project1/team': [studentCard],
  'GET /projects/project1': study
}

it('исключает выбранного участника из команды только после подтверждения', async () => {
  const key = 'DELETE /projects/project1/team/2'
  const { user, requests, routes } = await visit('/manage#teams', { ...fullTeam, [key]: null })
  await screen.findByText('Иван Петров')
  // У кнопок оценки и меню участника нет текстовых меток.
  const menu = screen.getAllByRole('button', { name: '' }).at(-1)!
  const remove = async () => {
    await user.click(menu)
    await user.click(await screen.findByText('Исключить пользователя'))
  }
  await remove()
  await user.click(await screen.findByText('Отмена'))
  expect(requests(key)).toHaveLength(0)
  await remove()
  Object.assign(routes, managed)
  await user.click(await screen.findByText('Исключить'))
  expect(await screen.findByText('Команда пока формируется')).toBeVisible()
  expect(requests(key)).toHaveLength(1)
})

it('сохраняет фокус при вводе причины отклонения проекта с клавиатуры', async () => {
  const { user } = await visit('/moderation#projects', moderation)
  await user.click(await screen.findByText('Отклонить проект полностью'))
  const reason = await screen.findByPlaceholderText(/Нарушения правил/)
  await user.type(reason, 'Спам')
  expect(reason).toHaveValue('Спам')
  expect(reason).toHaveFocus()
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('dialog')).toBeNull()
})

it('доступны действия над заявкой, даже если профиль студента не загрузился', async () => {
  const key = 'POST /applications/app1/status/rejected'
  const { user, requests, routes } = await visit('/manage#teams', {
    ...candidates(), 'GET /users/2': failure(422), [key]: null
  })
  await user.click(await screen.findByLabelText('Развернуть отклики'))
  expect(await screen.findByText('Студент #2')).toBeInTheDocument()
  routes['GET /applications'] = { applications: [], total: 0 }
  await user.click(screen.getByText('Отклонить'))
  expect(await screen.findByText('Пригласить пользователя')).toBeVisible()
  expect(requests(key)).toHaveLength(1)
})

it('после решения по жалобе обновляет только запрошенную страницу очереди', async () => {
  const search = 'GET /moderation/complaints'
  const update = 'PUT /moderation/complaints/c1'
  const page = { offset: 10, limit: 5 }
  const { requests, routes } = backend({
    [search]: { ...page, items: [{ id: 'c1', status: 'Pending' }], total: 11 },
    [update]: null
  })
  const { result } = renderHook(() => ({
    list: useModerationComplaints(page), review: useResolveComplaint()
  }), { wrapper: AppProvider })
  await waitFor(() => expect(result.current.list.data?.items[0].status).toBe('Pending'))
  routes[search] = { ...page, items: [], total: 10 }
  await act(() => result.current.review.mutateAsync({ id: 'c1', payload: { status: 'Dismissed' } }))
  await waitFor(() => expect(result.current.list.data?.total).toBe(10))
  expect(requests(search).map(r => r.params)).toEqual([page, page])
  expect(requests(update)[0].body).toEqual({ status: 'Dismissed' })
})

it('клиент групп чекпоинтов сохраняет даты и передаёт один и тот же идентификатор для изменений', async () => {
  const group = { id: 'cp', checkpoints: [{ title: 'Отчёт', deadline: '2028-02-29' }] }
  const key = '/projects/checkpoints'
  const { requests } = backend({
    ['GET ' + key]: { checkpoints: [group], total: 7 }, ['POST ' + key]: { checkpointId: group.id },
    ['PUT ' + key + '/cp']: null, ['DELETE ' + key + '/cp']: null
  })
  const page = await getCheckpointGroups(2, 6)
  expect(requests('GET ' + key)[0].params).toEqual({ limit: 2, offset: 6 })
  expect(page.total).toBe(7)
  const [saved] = page.checkpointGroups
  const id = await createCheckpointGroup(saved)
  await editCheckpointGroup({ ...saved, id })
  await removeCheckpointGroup(id)
  expect(requests('POST ' + key)[0].body).toMatchObject({ checkpoints: group.checkpoints })
  expect(requests('PUT ' + key + '/cp')[0].body).toMatchObject(group)
  expect(requests('DELETE ' + key + '/cp')).toHaveLength(1)
})

it('даёт принять найденный отклик без дублирующего приглашения', async () => {
  const action = 'POST /applications/app1/status/approved'
  const { user, requests } = await visit('/manage#teams', {
    ...candidates(), 'GET /users': { users: [studentCard], total: 1 }, [action]: null
  })
  const toggle = await screen.findByLabelText('Развернуть отклики')
  await user.click(toggle.previousElementSibling as HTMLButtonElement)
  const search = await screen.findByPlaceholderText(/Введите имя/)
  await user.type(search, 'Иван')
  await screen.findByText('Уже откликнулся')
  expect(screen.queryByText('Пригласить')).toBeNull()
  await user.click(screen.getByText('Принять отклик'))
  await waitFor(() => expect(requests(action)).toHaveLength(1))
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(requests('POST /applications')).toHaveLength(0)
})

it('после пустой выдачи очищает поиск и отмечает занятых студентов и отклонённые приглашения', async () => {
  const declined = { ...application, applicationType: 'Invitation', status: 'Rejected', studentID: 3 }
  const busy = { ...study, id: 'project2', status: 'InProgress' }
  const other = { ...studentCard, userId: 3, meta: { firstName: 'Ирина', lastName: 'Петрова' } }
  const { user, requests, routes } = await visit('/manage#teams', {
    ...managed,
    'GET /applications': ({ params }) => params.mode === 'AsOwner'
      ? { applications: [declined], total: 1 } : { applications: [], total: 0 },
    'GET /users/3': { ...student, ...other, roles: student.roles },
    'GET /users': { users: [], total: 0 },
    'GET /projects': { hits: [available, busy, { ...study, id: 'ended', status: 'Completed' }], total: 3 }
  })
  await user.click(await screen.findByText('Пригласить пользователя'))
  const input = await screen.findByPlaceholderText(/Введите имя/)
  await user.type(input, 'Никого')
  await user.click(await screen.findByText('Очистить поиск'))
  expect(input).toHaveValue('')
  routes['GET /users'] = { users: [studentCard, other], total: 2 }
  await user.type(input, 'Петров')
  await user.click(await screen.findByText('Уже в команде'))
  await user.click(screen.getByText('Приглашение отклонено'))
  expect(requests('POST /applications')).toHaveLength(0)
  expect(requests('GET /users').map(r => r.params.query)).toEqual(['Никого', 'Петров'])
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('dialog')).toBeNull()
})

it('открывает ведомость с выбранным участником команды', async () => {
  const { user, router } = await visit('/manage#teams', {
    ...fullTeam, 'GET /projects/project1/sprints': []
  })
  await screen.findByText('Иван Петров')
  await user.click(screen.getAllByRole('button', { name: '' }).at(-1)!)
  await user.click(await screen.findByText('Оценить работу участника'))
  await waitFor(() => expect(router.state.location.hash).toBe('#grades'))
  expect(router.state.location.search).toBe('?projectId=project1')
  expect(router.state.location.state).toMatchObject({ projectId: 'project1', studentId: '2' })
})

it('открывает проект по прямой ссылке из другой страницы очереди и переключается на соседнюю карточку', async () => {
  const linked = {
    ...study, id: 'outside', status: 'Pending', meta: { ...study.meta, title: 'Внешняя заявка' },
    repository: [{ platformId: 'git', name: 'Git', url: 'https://code.example.org/map' }],
    taskTracker: [{ platformId: 'tasks', name: 'Доска', url: 'https://tasks.example.org/1' }],
    otherPlatforms: [{ platformId: 'docs', name: 'Wiki', url: 'https://docs.example.org/1' }]
  }
  const { user, requests } = await visit('/moderation?projectId=outside#projects', {
    ...moderation, 'GET /projects/outside': linked, 'GET /projects/outside/review': {}
  })
  expect(await screen.findByText('https://code.example.org/map')).toBeVisible()
  expect(screen.getByText('https://tasks.example.org/1')).toBeVisible()
  expect(screen.getByText('https://docs.example.org/1')).toBeVisible()
  expect(requests('GET /projects/outside')).toHaveLength(1)
  await user.click(screen.getByText(study.meta.title))
  await waitFor(() => expect(screen.queryByText('https://code.example.org/map')).toBeNull())
  expect(screen.getByText('Опубликовать проект')).toBeVisible()
})

it('не даёт повторно модерировать уже опубликованный проект из старой ссылки', async () => {
  const { requests } = await visit('/moderation?projectId=project1#projects', {
    ...moderation, 'GET /projects': emptyProjects, 'GET /projects/project1': study
  })
  await waitFor(() => expect(requests('GET /projects/project1')).toHaveLength(1))
  expect(await screen.findByText('Нет проектов на модерации')).toBeVisible()
  expect(screen.queryByText('Опубликовать проект')).toBeNull()
  expect(requests('GET /projects/project1/review')).toHaveLength(0)
})

it('отличает недоступную очередь модерации от уже разобранной', async () => {
  await visit('/moderation#projects', { ...moderation, 'GET /projects': failure(503) })
  expect(await screen.findByText('Не удалось загрузить проекты на модерацию')).toBeVisible()
  expect(screen.queryByText('Нет проектов на модерации')).toBeNull()
  expect(screen.queryByText('Опубликовать проект')).toBeNull()
})
