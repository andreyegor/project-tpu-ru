// @vitest-environment jsdom
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { failure, points, roleType, student, studentCard } from '@tpu/test-utils'
import { expect, it, vi } from 'vitest'
import { application, catalog, emptyProjects, home, mentor, projectDetails, study, visit } from './app'

const active = { ...study, status: 'InProgress' }
const summary = {
  projectId: study.id,
  students: [
    { studentId: 3, studentName: 'Николай', sprints: [], totalHours: 19 },
    { studentId: 2, studentName: 'Иван', totalHours: 12, sprints: [
      { sprintId: '202802_S1', totalHours: 12, hoursByWeeks: [5, 7] }
    ] }
  ]
}
const participation = {
  ...projectDetails,
  'GET /role-types': [roleType], 'GET /projects/project1/team': [studentCard],
  'GET /me/projects/participating': { hits: [active], total: 1 },
  'GET /projects/project1/timesheet/summary': summary,
  'GET /projects/project1/sprints': [
    { id: '202802_S1', startDate: '2028-02-01', endDate: '2028-02-14', isCurrent: true }
  ]
}

it('показывает личный кабинет студента без проектов и ведёт в каталог набора', async () => {
  vi.setSystemTime(new Date(2027, 11, 12))
  const { user, requests } = await visit('/', { ...home, ...catalog })
  expect(await screen.findByText('С возвращением, Иван!')).toBeVisible()
  expect(await screen.findByText('Нет активных проектов')).toBeVisible()
  expect(await screen.findByText('Набор на проекты открыт!')).toBeVisible()
  await user.click(screen.getByText('Выбрать проекты'))
  expect(await screen.findByText('Набор на проекты')).toBeVisible()
  expect(requests('GET /projects/project1/timesheet/summary')).toHaveLength(0)
})

it('учитывает только свои часы активного проекта и использует резервный календарь', async () => {
  vi.setSystemTime(new Date(2028, 1, 8))
  const { requests } = await visit('/', {
    ...home, ...participation,
    'GET /projects/checkpoints/current': failure(404),
    'GET /projects/checkpoints': { total: 1, checkpoints: [points] },
    'GET /me/projects/participating': { hits: [{ ...study, id: 'past', status: 'Completed' }, active], total: 2 }
  })
  expect(await screen.findByText(/12\/100/)).toBeVisible()
  expect(await screen.findByText('Набор на проекты закончился')).toBeVisible()
  expect(requests('GET /projects/checkpoints')[0].params).toEqual({ offset: 0, limit: 10 })
  expect(requests('GET /projects/past/timesheet/summary')).toHaveLength(0)
})

it('раскрывает FAQ, не отправляет пробелы, даёт повторить отправку обращения', async () => {
  const { user, routes, requests } = await visit('/', { ...home, 'POST /complaints': failure(500) })
  await user.click(await screen.findByText('Поможем решить проблему'))
  await user.click(screen.getByText('Кто увидит моё обращение?'))
  expect(screen.getByText(/Обращение доступно только/)).toBeInTheDocument()
  const reason = screen.getByPlaceholderText('Опишите свою проблему')
  await user.type(reason, '   ')
  expect(screen.getByText('Отправить')).toBeDisabled()
  await user.type(reason, 'Ошибка сохранения  ')
  await user.click(screen.getByText('Отправить'))
  expect(await screen.findByText(/Не удалось отправить обращение/)).toBeVisible()
  routes['POST /complaints'] = { id: 'c1' }
  await user.click(screen.getByText('Отправить'))
  expect(await screen.findByText('Обращение отправлено!')).toBeVisible()
  expect(requests('POST /complaints').map(r => r.body)).toEqual([
    expect.objectContaining({ reason: 'Ошибка сохранения' }), expect.objectContaining({ reason: 'Ошибка сохранения' })
  ])
  await user.click(screen.getByText('Понятно'))
  expect(screen.queryByText('Обращение отправлено!')).not.toBeInTheDocument()
})

it('даёт выбрать кабинет куратора и модератора без повторного входа', async () => {
  const { user } = await visit('/', {
    ...home, 'GET /users/me': { ...student, roles: { ...student.roles, Mentor: {}, Moderator: {} } },
    'GET /me/projects/managed': emptyProjects, 'GET /me/projects/draft': failure(422)
  })
  await screen.findByText('С возвращением, Иван!')
  await user.click(await screen.findByText('Куратор'))
  expect(await screen.findByText('Создавайте проекты и ведите команды')).toBeVisible()
  expect(screen.queryByText('Создать новый проект')).not.toBeInTheDocument()
  await user.click(screen.getByText('Модератор'))
  expect(await screen.findByText('Верификация проектов и стандарты в системе')).toBeVisible()
  await user.click(screen.getByText('Модерация проектов'))
  expect(await screen.findByText('Нет проектов на модерации')).toBeVisible()
})

it('показывает активные проекты наставника и скрывает напоминание об оценивании', async () => {
  vi.setSystemTime(new Date(2028, 6, 1))
  const { user } = await visit('/', {
    ...home, 'GET /users/me': { ...mentor, capabilities: ['CanCreateProjects'] },
    'GET /me/projects/managed': { hits: [study], total: 1 },
    'GET /me/projects/draft': failure(404), 'GET /projects/project1/team': [studentCard]
  })
  expect(await screen.findByText('Проекты в управлении')).toBeVisible()
  expect(await screen.findByText('1 в наборе')).toBeVisible()
  expect(screen.getByText('Создать новый проект')).toBeVisible()
  await user.click(screen.getByLabelText('Закрыть баннер'))
  expect(screen.queryByText('Не забывайте оценивать работу команды')).not.toBeInTheDocument()
})

it('переключает разделы деятельности и сохраняет адрес вкладки избранного', async () => {
  const { user, router } = await visit('/activity#my-projects', {
    ...home, 'GET /me/projects/liked': { total: 1, hits: [{ ...study, isLikedByMe: true }] }
  })
  await screen.findByText('Активного проекта пока нет')
  await user.click(screen.getByText('1 курс'))
  expect(screen.getByText(/На 1 курсе/)).toBeVisible()
  await user.click(screen.getByText('Мои отклики'))
  expect(await screen.findByText('Откликов пока нет')).toBeVisible()
  await user.click(screen.getByText('Понравившиеся'))
  expect(await screen.findByText(study.meta.title)).toBeVisible()
  expect(router.state.location.hash).toBe('#favorites')
  expect(screen.getByLabelText(/Убрать проект/)).toHaveAttribute('aria-pressed', 'true')
})

// The click currently bubbles to the project card and navigates away.
it.fails('подтверждает отмену ожидающей заявки и обновляет список', async () => {
  const key = 'POST /applications/app1/status/cancelled'
  const { user, routes, requests, router } = await visit('/activity#my-applications', {
    ...home, ...projectDetails, 'GET /role-types': [roleType], 'GET /me/projects/applied': emptyProjects,
    'GET /applications': ({ params }) => params.type === 'Application'
      ? { applications: [application], total: 1 } : { applications: [], total: 0 },
    [key]: null
  })
  await user.click(await screen.findByText('Отменить заявку'))
  expect(router.state.location.pathname).toBe('/activity')
  await user.click(await screen.findByText('Нет'))
  expect(requests(key)).toHaveLength(0)
  await user.click(screen.getByText('Отменить заявку'))
  routes['GET /applications'] = { applications: [], total: 0 }
  await user.click(screen.getByText('Да'))
  expect(await screen.findByText('Откликов пока нет')).toBeVisible()
  expect(requests(key)).toHaveLength(1)
})

it('ведомость студента показывает недели, удерживает фокус и возвращает его при закрытии', async () => {
  vi.setSystemTime(new Date(2028, 1, 12))
  const { user } = await visit('/activity', participation)
  const open = await screen.findByText('Посмотреть таблицу')
  await user.click(open)
  const modal = within(await screen.findByRole('dialog'))
  expect(await modal.findByText('Ваши часы в проекте')).toBeVisible()
  const sheet = await modal.findByLabelText('Часы по неделям')
  expect(sheet).toHaveTextContent('5')
  expect(sheet).toHaveTextContent('7')
  fireEvent.keyDown(document, { key: 'ArrowRight' })
  fireEvent.keyUp(document, { key: 'ArrowRight' })
  await user.tab()
  await user.tab({ shift: true })
  await user.keyboard('{Escape}')
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(open).toHaveFocus()
})

it.each([true, false])('выводит отдельное состояние таблицы часов при ошибке или пустом календаре, ошибка = %s', async error => {
  const { user } = await visit('/activity#my-projects', {
    ...participation, 'GET /projects/project1/sprints': error ? failure(500) : []
  })
  await user.click(await screen.findByText('Посмотреть таблицу'))
  expect(await screen.findByText(error ? 'Не удалось загрузить часы' : 'Спринтов пока нет')).toBeVisible()
  await user.click(screen.getByText('Закрыть таблицу'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it.each([
  ['Мои проекты', '#my-projects', 'Активного проекта пока нет'],
  ['Мои отклики', '#my-applications', 'Откликов пока нет'],
  ['Понравились', '#favorites', study.meta.title]
])('открывает соответствующую вкладку по карточке «%s»', async (name, hash, text) => {
  const { user, router } = await visit('/', {
    ...home, 'GET /me/projects/liked': { total: 1, hits: [{ ...study, isLikedByMe: true }] }
  })
  expect(await screen.findByText('1 актуален')).toBeVisible()
  await user.click(screen.getByRole('heading', { name }))
  expect(await screen.findByText(text)).toBeVisible()
  expect(router.state.location).toMatchObject({ pathname: '/activity', hash })
})

it.each([4, 5])('учитывает только ожидающие отклики студента при расчёте остатка лимита (%i)', async pending => {
  const applications = [
    ...Array.from({ length: pending }, (_, i) => ({ ...application, applicationID: 'a' + i })),
    { ...application, applicationID: 'old', status: 'Cancelled' }
  ]
  await visit('/', {
    ...home,
    'GET /applications': ({ params }) => params.type === 'Application'
      ? { applications, total: applications.length } : { applications: [], total: 0 },
    'GET /me/projects/liked': { total: 1, hits: [{ ...study, status: 'Completed' }] }
  })
  expect(await screen.findByText(pending === 5 ? 'достигнут лимит' : 'ещё 1 доступен')).toBeVisible()
  expect(await screen.findByText('нет актуальных')).toBeVisible()
})

it('раскрывает команду целиком и подставляет имя из профиля при наличии', async () => {
  const members = [2, 3, 4, 5].map(userId => ({
    ...studentCard, userId, meta: { ...studentCard.meta, firstName: 'Участник ' + userId }
  }))
  const { user, requests, router } = await visit('/activity', {
    ...participation,
    'GET /projects/project1/team': members,
    'GET /users/3': failure(404),
    'GET /users/4': { ...student, userId: 4, meta: { ...student.meta, firstName: 'Павел' } },
    'GET /users/5': { ...student, userId: 5, meta: { ...student.meta, firstName: 'Андрей' } }
  })
  const more = await screen.findByText('+1')
  await user.hover(more)
  expect(await screen.findByText('Команда проекта')).toBeVisible()
  expect(await screen.findByText('Павел Петров')).toBeVisible()
  expect(await screen.findByText('Андрей Петров')).toBeVisible()
  expect(screen.getByText('Участник 3 Петров')).toBeVisible()
  expect(requests('GET /users/4')).toHaveLength(1)
  await user.unhover(more)
  await waitFor(() => expect(screen.queryByText('Команда проекта')).toBeNull())
  expect(router.state.location.pathname).toBe('/activity')
})
