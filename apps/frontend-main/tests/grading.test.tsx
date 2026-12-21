// @vitest-environment jsdom
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { failure, studentCard, type Routes } from '@tpu/test-utils'
import { backend, browser, mentor, projectDetails, study, visit } from './app'
import { AppProvider } from '@/app/providers'
import { ProjectScoringTable, ScoringTable } from '@/widgets/scoring-table'

const project = { ...study, status: 'InProgress' }
const sprint = { id: '202802_S1', startDate: '2028-02-01', endDate: '2028-02-14', isCurrent: true }
const current = '/projects/project1/sprints/202802_S1'
const statusKey = 'GET ' + current + '/grading-status'
const postKey = 'POST ' + current + '/hours'
const save = () => screen.getByRole('button', { name: 'Сохранить результат' })

function grading(weeks: { weekNumber: number, state: string, hours?: number }[]) {
  return {
    sprintId: sprint.id, overallState: 'Open',
    students: [{ studentId: 2, studentName: 'Иван Петров', weeks }]
  }
}

function report(routes: Routes = {}) {
  vi.setSystemTime(new Date(2028, 1, 13, 12))
  return visit('/manage#grades', {
    'GET /users/me': mentor,
    'GET /me/projects/managed': { hits: [project], total: 1 },
    'GET /projects/project1/team': [studentCard],
    'GET /projects/project1': project,
    'GET /projects/project1/sprints': [sprint],
    [statusKey]: grading([{ weekNumber: 1, state: 'WarningNeedsGrading' }, { weekNumber: 2, state: 'Open' }]),
    [postKey]: null,
    ...routes
  })
}

it('сохраняет нулевые и положительные часы одним запросом и перечитывает оценки', async () => {
  const { user, requests, routes } = await report()
  const first = await screen.findByLabelText('Иван Петров, неделя 1')
  const second = screen.getByLabelText('Иван Петров, неделя 2')
  expect(save()).toBeDisabled()
  await user.type(first, '0')
  await user.type(second, '12')
  fireEvent.change(second, { target: { value: '999' } })
  expect(second).toHaveValue('12')
  routes[statusKey] = grading([
    { weekNumber: 1, state: 'Closed', hours: 0 },
    { weekNumber: 2, state: 'Open', hours: 12 }
  ])
  await user.click(save())
  await waitFor(() => expect(requests(statusKey)).toHaveLength(2))
  expect(requests(postKey).map(r => r.body)).toEqual([{ records: [
    { studentId: 2, weekNumber: 1, hours: 0 }, { studentId: 2, weekNumber: 2, hours: 12 }
  ] }])
  await waitFor(() => expect(save()).toBeDisabled())
  expect(screen.getByLabelText(/неделя 1/)).toBeDisabled()
  expect(screen.getByLabelText(/неделя 2/)).toHaveValue('12')
})

it('разбивает черновик по спринтам, сохраняет номера недель API и пропускает будущий спринт', async () => {
  const previous = { id: 'first', startDate: '2028-01-18', endDate: '2028-01-31', isCurrent: false }
  const future = { id: 'later', startDate: '2028-02-15', endDate: '2028-02-28', isCurrent: false }
  const firstKey = 'POST /projects/project1/sprints/first/hours'
  const { user, requests } = await report({
    'GET /projects/project1/sprints': [sprint, future, previous],
    'GET /projects/project1/sprints/first/grading-status': {
      ...grading([{ weekNumber: 2, state: 'DangerNeedsGrading' }]), sprintId: previous.id
    },
    [firstKey]: null
  })
  const currentWeek = await screen.findByLabelText(/неделя 3/)
  expect(screen.getByRole('button', { name: '3' })).toBeDisabled()
  await user.type(currentWeek, '5')
  await user.click(screen.getByRole('button', { name: '1' }))
  expect(screen.getByLabelText('Участника тогда ещё не было в проекте')).toHaveTextContent('—')
  await user.type(screen.getByLabelText(/неделя 2/), '8')
  await user.click(save())
  await waitFor(() => expect(requests(firstKey)).toHaveLength(1))
  expect(requests(firstKey)[0].body).toEqual({ records: [{ studentId: 2, weekNumber: 2, hours: 8 }] })
  expect(requests(postKey)[0].body).toEqual({ records: [{ studentId: 2, weekNumber: 1, hours: 5 }] })
  await waitFor(() => expect(save()).toBeDisabled())
})

it('при ошибке сервера сохраняет ввод до отмены, а при очистке возвращает записанные часы', async () => {
  const { user, requests } = await report({
    [statusKey]: grading([{ weekNumber: 1, state: 'Open', hours: 3 }, { weekNumber: 2, state: 'LockedBeforeMidweek' }]),
    [postKey]: failure(409)
  })
  const field = await screen.findByLabelText(/неделя 1/)
  expect(screen.getByLabelText('Оценивание недели ещё не открыто', { selector: 'span' })).toBeInTheDocument()
  await user.clear(field)
  await user.tab()
  expect(field).toHaveValue('3')
  expect(save()).toBeDisabled()
  await user.clear(field)
  await user.type(field, '4')
  await user.click(save())
  expect(await screen.findByText('Не удалось сохранить часы')).toBeVisible()
  expect(field).toHaveValue('4')
  expect(requests(statusKey)).toHaveLength(1)
  await user.click(screen.getByText('Отменить'))
  expect(field).toHaveValue('3')
  expect(save()).toBeDisabled()
})

it('предлагает сохранить ввод при смене вкладки и уходит только после подтверждения', async () => {
  const { user, requests, router } = await report()
  await user.type(await screen.findByLabelText(/неделя 1/), '11')
  const leave = screen.getByText('Все проекты')
  await user.click(leave)
  await user.click(await screen.findByText('Вернуться к редактированию'))
  expect(router.state.location.hash).toBe('#grades')
  expect(screen.getByLabelText(/неделя 1/)).toHaveValue('11')
  await user.click(leave)
  await user.click(await screen.findByText('Покинуть страницу'))
  expect(await screen.findByText('Активные проекты')).toBeVisible()
  expect(router.state.location.hash).toBe('#projects')
  expect(requests(postKey)).toHaveLength(0)
})

it('блокирует весь проект при просрочке даже при наличии открытой недели', async () => {
  await report({
    [statusKey]: grading([{ weekNumber: 1, state: 'BlockedOverdue' }, { weekNumber: 2, state: 'Open' }])
  })
  expect(await screen.findByText(/Оценивание заблокировано/)).toBeVisible()
  expect(screen.getByLabelText(/неделя 2/)).toBeDisabled()
  expect(save()).toBeDisabled()
})

it.each([
  ['Спринтов пока нет', []],
  ['Не удалось загрузить часы', failure(503)]
] as const)('показывает состояние «%s» без запроса оценок', async (message, result) => {
  const { requests } = await report({ 'GET /projects/project1/sprints': result })
  expect(await screen.findByText(message)).toBeVisible()
  expect(requests(statusKey)).toHaveLength(0)
})

const activeProject = (state: string) => ({
  ...projectDetails,
  'GET /users/me': mentor,
  'GET /me/projects/managed': { hits: [project], total: 1 },
  'GET /projects/project1/team': [studentCard],
  'GET /projects/project1': project,
  'GET /projects/project1/sprints': [sprint],
  [statusKey]: {
    ...grading([{ weekNumber: 1, state }, { weekNumber: 2, state: 'Open', hours: 0 }]),
    overallState: state
  }
})

it.each(['Open', 'WarningNeedsGrading', 'DangerNeedsGrading'])(
  'показывает в карточке число пропущенных оценок и открывает ведомость при %s', async state => {
    vi.setSystemTime(new Date(2028, 1, 13))
    const { user, router } = await visit('/manage#projects', activeProject(state))
    const count = await screen.findByText('Нужно оценить: 1')
    await user.hover(count)
    await user.unhover(count)
    await user.click(screen.getByText('Проставить баллы'))
    expect(await screen.findByLabelText('Иван Петров, неделя 2')).toHaveValue('0')
    expect(router.state.location.search).toBe('?projectId=project1')
    expect(router.state.location.hash).toBe('#grades')
  }
)

it('показывает наставнику порядок разблокировки без перехода с карточки', async () => {
  vi.setSystemTime(new Date(2028, 1, 13))
  const { user, router } = await visit('/manage#projects', activeProject('BlockedOverdue'))
  await user.click(await screen.findByText('Как разблокировать?'))
  expect(await screen.findByText(/обратитесь к администратору платформы/)).toBeVisible()
  expect(screen.queryByText('Проставить баллы')).toBeNull()
  await user.click(screen.getByText('Понятно'))
  expect(router.state.location.hash).toBe('#projects')
})

it('сводная таблица различает отсутствие в проекте, выставленные часы и будущие недели', async () => {
  vi.setSystemTime(new Date(2028, 1, 13))
  browser()
  backend({
    ...activeProject('Open'),
    'GET /projects/project1/sprints': [
      sprint, { id: 'next', startDate: '2028-02-15', endDate: '2028-02-29', isCurrent: false }
    ],
    [statusKey]: grading([{ weekNumber: 2, state: 'Closed', hours: 14 }])
  })
  render(<MemoryRouter><ProjectScoringTable projectId={project.id} /></MemoryRouter>, { wrapper: AppProvider })
  const scroll = await screen.findByRole('region', { name: 'Часы участников по неделям' })
  expect(scroll).toHaveTextContent('14 часов')
  expect(screen.getByTitle('Участника тогда ещё не было в проекте')).toHaveTextContent('—')
  expect(screen.getByLabelText('Ещё не начался')).toBeInTheDocument()
  expect(screen.getByText('Иван Петров')).toBeVisible()
  scroll.setPointerCapture = vi.fn()
  fireEvent.pointerDown(scroll, { pointerType: 'mouse', button: 0, pointerId: 1, clientX: 120 })
  fireEvent.pointerMove(scroll, { clientX: 40 })
  expect(scroll.scrollLeft).toBe(80)
  fireEvent.pointerUp(scroll)
  fireEvent.pointerMove(scroll, { clientX: 20 })
  expect(scroll.scrollLeft).toBe(80)

  // JSDOM не рассчитывает размеры дорожки и скроллера.
  Object.defineProperties(scroll, { scrollWidth: { value: 1000 }, clientWidth: { value: 400 } })
  fireEvent.scroll(scroll)
  const track = scroll.parentElement!.nextElementSibling as HTMLElement
  const thumb = track.firstElementChild as HTMLElement
  Object.defineProperty(track, 'clientWidth', { value: 200 })
  expect(thumb).toHaveStyle({ width: '40%', left: '8%' })
  const scrollBy = vi.spyOn(scroll, 'scrollBy')
  fireEvent.pointerDown(track, { button: 0, clientX: 180 })
  expect(scrollBy).toHaveBeenCalledWith({ left: 400, behavior: 'smooth' })
  thumb.setPointerCapture = vi.fn()
  fireEvent.pointerDown(thumb, { button: 0, clientX: 12 })
  fireEvent.pointerMove(thumb, { clientX: 22 })
  fireEvent.pointerUp(thumb)
  expect(scroll.scrollLeft).toBe(130)
})

it.each([
  { left: 570, expected: 300 },
  { left: 170, expected: 0 }
])('центрирует текущую неделю между закреплёнными колонками при смещении $left', ({ left, expected }) => {
  browser()
  vi.useFakeTimers()
  const model = {
    sprints: [{ ...sprint, isFuture: false }], currentWeekIndex: 1, students: []
  }
  render(<ScoringTable model={model} />)
  const scroll = screen.getByRole('region', { name: 'Часы участников по неделям' })
  Object.defineProperty(scroll, 'clientWidth', { value: 500 })
  vi.spyOn(scroll, 'getBoundingClientRect').mockReturnValue(new DOMRect(30, 0, 500, 60))
  vi.spyOn(screen.getByText('Участник проекта'), 'getBoundingClientRect').mockReturnValue(new DOMRect(30, 0, 140, 60))
  vi.spyOn(screen.getByText('Результат'), 'getBoundingClientRect').mockReturnValue(new DOMRect(450, 0, 80, 60))
  const current = screen.getByText('н. 2')
  expect(current).toHaveAttribute('data-current-week', 'true')
  vi.spyOn(current, 'getBoundingClientRect').mockReturnValue(new DOMRect(left, 0, 80, 30))
  act(() => vi.advanceTimersByTime(100))
  expect(scroll.scrollLeft).toBe(expected)
})
