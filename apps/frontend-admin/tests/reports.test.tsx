// @vitest-environment jsdom
import { screen, within } from '@testing-library/react'
import { failure, project, role, studentCard } from '@tpu/test-utils'
import { expect, it, vi } from 'vitest'
import { visit } from './app'

const participants = '/reports?tab=participants'
const second = { ...project, id: 'project2', meta: { title: 'Второй проект', description: '' } }
const guest = { userId: 7, email: 'guest@example.org', meta: { firstName: 'Ольга', lastName: 'Павлова' } }
const extra = { ...studentCard, userId: 20, email: 'other@example.org', meta: { firstName: 'Пётр', lastName: 'Соколов' } }
const report = {
  'GET /projects': { hits: [project, second], total: 2 },
  'GET /users': { users: [studentCard, extra, guest], total: 3 }
}

it('считает укомплектованность по минимуму каждой роли, сортирует и листает проекты', async () => {
  const hits = [
    { ...project, roles: [{ ...role, places: [2, 3, 4] }] },
    { ...second, roles: [{ ...role, places: [2, 3] }], status: 'InProgress' },
    ...Array.from({ length: 9 }, (_, i) => ({
      ...project, id: String(i), meta: { title: 'Команда ' + i }, roles: i ? [role] : undefined,
      status: i ? 'NeedsRework' : 'Pending'
    }))
  ]
  const { user, router } = await visit('/reports', { 'GET /projects': { hits, total: 105 }, 'GET /users': { total: 0 } })
  expect(await screen.findByTitle('Не готовы: 9')).toBeInTheDocument()
  expect(screen.getByTitle('Собраны: 1')).toBeInTheDocument()
  expect(screen.getByTitle('Основные роли: 1')).toBeInTheDocument()
  expect(screen.getByText(/по 11 из 105 проектам/)).toBeVisible()
  expect(screen.getAllByRole('row')[1]).toHaveTextContent('Команда 0')
  await user.click(screen.getByLabelText('Следующая страница'))
  const last = screen.getAllByRole('row')[1]
  expect(last).toHaveTextContent('Собраны')
  expect(last).toHaveTextContent('Разработчик 3/3')
  expect(within(last).getByRole('link')).toHaveAttribute('href', '/projects/project1')
  await user.click(screen.getByRole('tab', { name: 'Участники' }))
  expect(router.state.location.search).toContain('tab=participants')
  await user.click(screen.getByRole('tab', { name: 'Проекты' }))
  expect(router.state.location.search).not.toContain('participants')
})

it('объединяет страницы без повторов и предупреждает, если пришла лишь часть данных', async () => {
  const students = Array.from({ length: 26 }, (_, i) => ({
    ...studentCard, userId: 100 + i, meta: { ...studentCard.meta, lastName: 'Студент ' + i }
  }))
  const { user, requests } = await visit(participants, {
    'GET /users': ({ params }) => ({ users: params.offset ? [students[0], guest] : students, total: 51 }),
    'GET /projects': ({ params }) => ({ hits: params.offset ? [project, second] : [project], total: 101 })
  })
  expect(await screen.findByText(/Показана неполная выборка/)).toHaveTextContent('27 из 51 пользователей и 2 из 101 проектов')
  expect(requests('GET /users').map(r => r.params.offset)).toEqual([0, 50])
  expect(requests('GET /projects').map(r => r.params.offset)).toEqual([0, 100])
  await user.click(screen.getByLabelText('Страница 2'))
  expect(screen.getAllByRole('row')).toHaveLength(2)
  await user.click(screen.getByText('Все пользователи'))
  expect(screen.getByText('Все (27)')).toBeVisible()
  expect(screen.getByText(guest.email)).toBeVisible()
  await user.click(screen.getByText('Только студенты'))
  expect(screen.getByText('Все (26)')).toBeVisible()
})

it('считает только активные проекты, отбирает участников и выгружает отфильтрованный CSV', async () => {
  const title = 'Мой "проект";\nплан'
  const { user } = await visit(participants, {
    ...report,
    'GET /projects': {
      total: 2, hits: [
        { ...project, roles: [role, role], meta: { ...project.meta, title } },
        { ...second, status: 'Completed', roles: [{ ...role, places: [20] }] }
      ]
    }
  })
  expect(await screen.findByTitle('Без проекта: 1')).toBeInTheDocument()
  expect(screen.getByTitle('В команде: 1')).toBeInTheDocument()
  await user.click(screen.getByText('Без проекта (1)'))
  expect(screen.queryByText(studentCard.email)).not.toBeInTheDocument()
  await user.click(screen.getByText('В команде (1)'))
  expect(screen.getAllByText('Разработчик')).toHaveLength(1)
  await user.click(screen.getByText('Все (2)'))
  const search = screen.getByPlaceholderText(/Поиск по ФИО/)
  await user.type(search, 'несуществующий')
  expect(screen.getByText('Участники не найдены')).toBeVisible()
  expect(screen.getByText('Экспорт CSV')).toBeDisabled()
  await user.clear(search)
  await user.type(search, 'план')
  expect(screen.getAllByRole('row')).toHaveLength(2)

  const save = vi.fn<(blob: Blob) => string>(() => 'blob:report')
  const revoke = vi.fn()
  vi.stubGlobal('URL', class extends URL {
    static createObjectURL = save
    static revokeObjectURL = revoke
  })
  const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
  await user.click(screen.getByText('Экспорт CSV'))
  expect(click).toHaveBeenCalledOnce()
  expect(revoke).toHaveBeenCalledWith('blob:report')
  const reader = new FileReader()
  const csv = new Promise<string>(resolve => { reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : '') })
  reader.readAsText(save.mock.calls[0][0])
  expect((await csv).split('\r\n')).toEqual([
    'ФИО;Email;Роль;Статус;Проекты и роли',
    'Петров Иван;student@example.org;Студент;В команде;"Мой ""проект""; план (Разработчик)"'
  ])
})

it('объединяет календарь и ведомость, отличает нули от пропусков и показывает команду', async () => {
  const { user } = await visit(participants, {
    ...report,
    'GET /users/2/scores': { userId: 2, totalScore: 51 },
    'GET /projects/project1/sprints': [
      { id: '202802_S2', startDate: '2028-02-15', endDate: '2028-02-29', isCurrent: true },
      { id: '202802_S1', startDate: '2028-02-01', endDate: '2028-02-14', isCurrent: false }
    ],
    'GET /projects/project1/timesheet/summary': {
      projectId: project.id, students: [
        { studentId: 2, studentName: 'Петров Иван', totalHours: 9, sprints: [
          { sprintId: '202802_S2', hoursByWeeks: [0, 6], totalHours: 6 },
          { sprintId: '202801_S2', hoursByWeeks: [3], totalHours: 3 }
        ] },
        { studentId: 20, studentName: 'Соколов Пётр', totalHours: 0 }
      ]
    },
    'GET /projects/project2/sprints': [], 'GET /projects/project2/timesheet/summary': { projectId: 'project2' }
  })
  await user.click(await screen.findByText('Таблица спринтов'))
  const modal = within(screen.getByRole('dialog'))
  await modal.findByText('Текущий')
  expect(modal.getByText('51')).toBeVisible()
  const rows = modal.getAllByRole('row')
  expect(rows[1]).toHaveTextContent('01.02.2028 — 14.02.2028')
  expect(within(rows[2]).getAllByRole('cell').slice(-3).map(c => c.textContent)).toEqual(['0', '6', '6'])
  expect(rows[3]).toHaveTextContent('202801_S2')
  await user.click(modal.getByText('Вся команда проекта (2)'))
  expect(modal.getByText('Соколов Пётр')).toHaveAttribute('href', '/user/20')
  expect(modal.getByText('Текущий')).toBeVisible()
  await user.click(modal.getByRole('tab', { name: second.meta.title }))
  expect(await modal.findByText('В ведомости команды пока нет записей')).toBeVisible()
  await user.click(modal.getByText('Только участник'))
  expect(modal.getByText('Данных по спринтам пока нет')).toBeVisible()
  await user.click(modal.getByLabelText('Закрыть'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('оставляет общий баланс при недоступной ведомости', async () => {
  const { user } = await visit(participants, {
    ...report, 'GET /users/2/scores': { userId: 2, totalScore: 35 },
    'GET /projects/project1/sprints': [], 'GET /projects/project1/timesheet/summary': failure(403)
  })
  await user.click(await screen.findByText('Таблица спринтов'))
  expect(await screen.findByText('Не удалось загрузить ведомость по спринтам')).toBeVisible()
  expect(within(screen.getByRole('dialog')).getByText('35')).toBeVisible()
})

it.each([
  { path: '/reports', data: { total: 0 }, message: 'Нет проектов' },
  { path: '/reports', data: failure(500), message: 'Не удалось загрузить данные' },
  { path: participants, data: failure(500), message: 'Не удалось загрузить список участников' }
])('$message', async ({ path, data, message }) => {
  await visit(path, { ...report, 'GET /projects': data })
  expect((await screen.findAllByText(message))[0]).toBeVisible()
})

it('фильтрует отчёт через показатели, меняет состав выборки и восстанавливает список при очистке поиска', async () => {
  const { user, requests } = await visit(participants, report)
  expect(await screen.findByText(studentCard.email)).toBeVisible()
  expect(screen.queryByText(guest.email)).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: /Без проекта.*от выборки/ }))
  expect(screen.queryByText(studentCard.email)).not.toBeInTheDocument()
  expect(screen.getByText(extra.email)).toBeVisible()
  await user.click(screen.getByRole('tab', { name: 'Все пользователи' }))
  expect(screen.getByText(guest.email)).toBeVisible()
  await user.click(screen.getByRole('button', { name: /В команде.*активных проектах/ }))
  expect(screen.getByText(studentCard.email)).toBeVisible()
  expect(screen.queryByText(guest.email)).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: /Всего.*пользователей/ }))
  const field = screen.getByPlaceholderText(/Поиск по ФИО/)
  await user.type(field, 'павлова')
  expect(screen.queryByText(extra.email)).not.toBeInTheDocument()
  expect(screen.getByText(guest.email)).toBeVisible()
  await user.click(within(field.parentElement!).getByRole('button'))
  expect(field).toHaveValue('')
  expect(screen.getByText(extra.email)).toBeVisible()
  await user.click(screen.getByRole('tab', { name: 'Только студенты' }))
  expect(screen.queryByText(guest.email)).not.toBeInTheDocument()
  expect(requests('GET /users')).toHaveLength(1)
})
