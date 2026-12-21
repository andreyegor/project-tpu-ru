// @vitest-environment jsdom
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { failure, points, roleType, skill } from '@tpu/test-utils'
import { catalog, emptyProjects, home, mentor, study, visit } from './app'

// A successful save calls navigate(-1). A delayed popstate from jsdom must
// not take the next form back to a page from a different test.
const go = vi.fn()
beforeEach(() => {
  go.mockReset()
  vi.spyOn(window.history, 'go').mockImplementation(go)
})

const meta = {
  title: 'Навигация по учебным корпусам политехнического университета',
  description: 'Приложение для студентов и преподавателей поможет найти аудиторию, расписание и короткий путь от входа до места занятий.'
}
const requirements = [
  'Маршрут начинается в точке, которую пользователь выбирает на карте',
  'Поиск аудитории поддерживает ввод номера корпуса и названия кафедры'
]
const prd = {
  prerequisites: meta.description.repeat(2),
  projectGoal: meta.description,
  keyFunctionality: requirements
}
const repository = { platformId: 'repo', name: 'Git', category: 'Repository', link: 'https://example.org/repo' }
const tracker = { platformId: 'tracker', name: 'Доска', category: 'TaskTracker', link: 'https://example.org/tasks' }
const complete = {
  ownerId: 1, type: 'Study', partnerId: 'partner1', checkpoints: points.id, customCheckpoints: [],
  meta, prdMeta: prd, primaryTag: 'web', tags: ['maps'],
  roles: [{
    roleTypeId: 'dev', placesCount: 2, minPlacesCount: 1,
    meta: { name: roleType.name, description: '' }, skills: [{ id: 'ts', skillName: 'TypeScript' }]
  }],
  extraFieldsForAll: { partnerName: 'Лаборатория', primaryTagName: 'Веб', tags: ['Карты'] },
  links: [repository, tracker]
}
const wizard = {
  ...catalog,
  'GET /users/me': { ...mentor, capabilities: ['CanCreateProjects'] },
  'GET /partners': { partners: [{ id: 'partner1', name: 'Лаборатория' }], total: 1 },
  'GET /tags': [{ groupId: 'tech', groupName: 'Технологии', tags: [study.primaryTag, ...study.tags] }],
  'GET /projects/checkpoints/current': points,
  'GET /skills': [skill], 'GET /platforms': [repository, tracker].map(link => ({ category: link.category, platforms: [link] })),
  'PUT /me/projects/draft': null, 'DELETE /me/projects/draft': null,
  'POST /projects': { projectId: 'new' }
}
function draft(currentStep: number, patch: object = {}) {
  return {
    ...wizard,
    'GET /me/projects/draft': { data: { ...complete, currentStep, highestStep: 5, ...patch } }
  }
}

const createPath = '/projects/create'
const draftPath = createPath + '?draft=true'
const editPath = createPath + '?projectId=project1'
const putDraft = 'PUT /me/projects/draft'
const submitLabel = 'Отправить на модерацию'
const next = 'К следующему шагу'
const fill = (input: HTMLElement, value: string) => fireEvent.change(input, { target: { value } })
const fillMain = () => {
  fill(screen.getByPlaceholderText(/FinTrack/), meta.title)
  fill(screen.getByPlaceholderText(/Кратко опишите идею/), meta.description)
}

it('отклоняет слишком короткое описание, проверяет выбор заказчика и сохраняет заполненные шаги', async () => {
  const { user, requests } = await visit(createPath, wizard)
  await user.click((await screen.findAllByText('Выбрать'))[0])
  await user.click(await screen.findByText(next))
  expect(screen.getByText('Минимум 35 символов')).toBeVisible()
  expect(screen.getByText('Минимум 100 символов')).toBeVisible()
  fillMain()
  await user.click(await screen.findByRole('radio', { name: 'Веб' }))
  await user.click(screen.getByRole('button', { name: 'Карты' }))
  await user.click(screen.getByText('Выберите заказчика'))
  await user.click(await screen.findByText('Лаборатория'))
  await user.click(screen.getByText(next))
  fill(await screen.findByPlaceholderText(/Текущая ситуация/), prd.prerequisites)
  fill(screen.getByPlaceholderText('Главный результат проекта'), prd.projectGoal)
  requirements.forEach((value, i) => fill(screen.getByPlaceholderText('Пункт ' + (i + 1)), value))
  await user.click(screen.getByText(next))
  expect(await screen.findByText('Компетенции проекта')).toBeInTheDocument()
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    type: 'Study', primaryTag: 'web', tags: ['maps'], partnerId: 'partner1',
    meta, prdMeta: prd, currentStep: 3, highestStep: 3, progress: { steps: { 1: 100 } }
  }))
  expect(requests('POST /projects')).toHaveLength(0)
  await waitFor(() => expect(go).toHaveBeenCalledWith(-1))
})

it('восстанавливает черновик и сохраняет основную информацию при смене формата', async () => {
  const { user, requests } = await visit(draftPath, draft(1))
  expect(await screen.findByDisplayValue(meta.title)).toBeVisible()
  await user.click(screen.getByText('Изменить'))
  await user.click((await screen.findAllByText('Выбрать'))[1])
  expect(await screen.findByDisplayValue(meta.description)).toBeVisible()
  await user.click(screen.getByText(next))
  expect(await screen.findByPlaceholderText('Главный результат проекта')).toHaveValue(prd.projectGoal)
  await user.click(screen.getByText('К предыдущему шагу'))
  await user.click(screen.getByText('Изменить'))
  await user.click((await screen.findAllByText('Выбрать'))[2])
  await user.click(await screen.findByText(next))
  fill(await screen.findByPlaceholderText('Стратегическое описание продукта'), meta.description)
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    type: 'Real', meta, prdMeta: { projectGoal: prd.projectGoal, productVision: meta.description }
  }))
})

it('добавляет сегменты целевой аудитории и требования в кейсовом проекте', async () => {
  const { user, requests } = await visit(draftPath, draft(2, {
    type: 'Case', prdMeta: { ...prd, audience: [], functional: ['', ''], problemStatement: '' }
  }))
  await user.click(await screen.findByText('Добавить сегмент'))
  fill(screen.getByPlaceholderText('Например: Студенты'), 'Первокурсники')
  fill(screen.getByPlaceholderText(/Опишите целевую аудиторию/), requirements[0])
  await user.click(screen.getByText('Добавить пункт'))
  const details = [...requirements, 'Показывать на карте входы в корпуса и время работы проходных']
  details.forEach((value, i) => fill(screen.getByPlaceholderText('Пункт ' + (i + 1)), value))
  fill(screen.getByPlaceholderText('Дополнительные вводные данные'), meta.description)
  await user.click(screen.getByText(next))
  await user.click(await screen.findByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    type: 'Case', currentStep: 3, prdMeta: {
      functional: details, problemStatement: meta.description,
      audience: [{ title: 'Первокурсники', description: requirements[0], minAge: 18, maxAge: 35 }]
    }
  }))
})

it('добавляет компетенцию с навыками и помечает её обязательной', async () => {
  const { user, requests } = await visit(draftPath, draft(3, { roles: [] }))
  await user.click(await screen.findByText('Добавить компетенцию'))
  await user.click(await screen.findByText('Разработчик'))
  await user.click(screen.getByText('Выбрать и продолжить'))
  expect(await screen.findByText('1. Разработчик')).toBeVisible()
  await user.click(screen.getByRole('checkbox'))
  await user.click(screen.getAllByRole('button', { name: '' }).at(-1)!)
  await user.click(await screen.findByText('TypeScript'))
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    roles: [{ roleTypeId: 'dev', placesCount: 1, minPlacesCount: 1, skills: [{ id: 'ts' }] }]
  }))
})

it('добавляет свою ключевую точку и сохраняет срок без сдвига часового пояса', async () => {
  const { user, requests } = await visit(draftPath, draft(4))
  await user.click(await screen.findByText('Добавить ключевую точку'))
  const dialog = within(screen.getByRole('dialog'))
  await user.click(dialog.getByText('Добавить'))
  expect(dialog.getByText('Введите название ключевой точки')).toBeVisible()
  fill(dialog.getByRole('textbox'), 'Первый показ')
  await user.click(dialog.getByText('Добавить'))
  expect(dialog.getByText('Выберите дату')).toBeVisible()
  fill(screen.getByRole('dialog').querySelector('input[type=date]')!, '2028-03-01')
  await user.click(dialog.getByText('Добавить'))
  expect(await screen.findByText('01.03.2028')).toBeVisible()
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    checkpoints: points.id, customCheckpoints: [{ title: 'Первый показ', deadline: '2028-03-01' }]
  }))
})

it('даёт ввести дату вручную при недоступном календаре браузера', async () => {
  const { user } = await visit(draftPath, draft(4))
  await user.click(await screen.findByText('Добавить ключевую точку'))
  const modal = screen.getByRole('dialog')
  const date = modal.querySelector<HTMLInputElement>('input[type=date]')!
  const error = new DOMException('Native picker is unavailable', 'NotSupportedError')
  const log = vi.spyOn(console, 'error').mockImplementation(() => {})
  date.showPicker = vi.fn(() => { throw error })
  fill(within(modal).getByRole('textbox'), 'Проверка прототипа')
  await user.click(date.closest('button')!)
  expect(date).toHaveFocus()
  expect(log).toHaveBeenCalledWith(error)
  fill(date, '2028-02-29')
  await user.click(within(modal).getByText('Добавить'))
  expect(await screen.findByText('29.02.2028')).toBeVisible()
  expect(screen.getByText('Проверка прототипа')).toBeVisible()
})

it('требует выбрать и заполнить ссылки на репозиторий и трекер', async () => {
  const { user } = await visit(draftPath, draft(4, { links: [] }))
  await user.click(await screen.findByText('Добавить'))
  const dialog = within(screen.getByRole('dialog'))
  await user.click(await dialog.findByText('Git'))
  const confirm = dialog.getByText('Выбрать и продолжить')
  await user.click(confirm)
  expect(dialog.getByText('Выберите хотя бы одну ссылку')).toBeVisible()
  await user.click(dialog.getByText('Доска'))
  await user.click(confirm)
  fill(screen.getByPlaceholderText('Пункт 1'), repository.link)
  fill(screen.getByPlaceholderText('Пункт 2'), tracker.link)
  await user.click(screen.getByText(next))
  expect(await screen.findByText(repository.link)).toBeVisible()
  expect(screen.getByText(tracker.link)).toBeVisible()
})

it('отправляет проверенные данные на модерацию и только затем удаляет черновик', async () => {
  const { user, requests, calls } = await visit(draftPath, draft(5, { tags: ['maps', 'removed'] }))
  await screen.findByText('01.02.2028')
  await user.click(await screen.findByText(submitLabel))
  await waitFor(() => expect(requests('DELETE /me/projects/draft')).toHaveLength(1))
  expect(requests('POST /projects').map(r => r.body)).toEqual([{
    type: 'Study', ownerId: 1, meta, partnerId: 'partner1', primaryTagId: 'web', tagIds: ['maps'],
    prdMeta: prd, checkpoints: points.id, customCheckpoints: [],
    roles: [{ roleTypeId: 'dev', skillIds: ['ts'], placesCount: 2, minPlacesCount: 1 }],
    repository: [{ platformId: 'repo', name: 'Git', url: repository.link }],
    taskTracker: [{ platformId: 'tracker', name: 'Доска', url: tracker.link }],
    otherPlatforms: []
  }])
  expect(calls.filter(r => !r.key.startsWith('GET')).map(r => r.key)).toEqual([
    'POST /projects', 'DELETE /me/projects/draft'
  ])
})

it.each([
  [403, /Недостаточно прав для создания/],
  [503, /Не удалось отправить проект/]
] as const)('оставляет черновик при ошибке создания %i', async (status, message) => {
  const { user, requests } = await visit(draftPath, { ...draft(5), 'POST /projects': failure(status) })
  await screen.findByText('01.02.2028')
  await user.click(await screen.findByText(submitLabel))
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(requests(putDraft)[0].body).toMatchObject({ meta, prdMeta: prd, currentStep: 5 })
  expect(requests('DELETE /me/projects/draft')).toHaveLength(0)
})

it('разрешает наставнику без права публикации сохранить только черновик', async () => {
  const { user, requests } = await visit(draftPath, { ...draft(5), 'GET /users/me': mentor })
  expect(await screen.findByText(/У вас нет права на создание/)).toBeVisible()
  expect(screen.getByRole('button', { name: submitLabel })).toBeDisabled()
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft)).toHaveLength(1))
  expect(requests('POST /projects')).toHaveLength(0)
})

it('объясняет недоступность конструктора на телефоне и копирует ссылку', async () => {
  const { user } = await visit(createPath, wizard, 390)
  expect(await screen.findByText('Эта страница доступна только с ПК')).toBeVisible()
  await user.click(screen.getByText('Отправить ссылку'))
  expect(await screen.findByText('Ссылка скопирована')).toBeVisible()
  expect(await navigator.clipboard.readText()).toBe(window.location.href)
})

it('показывает ошибку, если редактируемый проект удалён', async () => {
  const { requests } = await visit(editPath, { ...wizard, 'GET /projects/project1': failure(404) })
  expect(await screen.findByText('Проект не найден')).toBeVisible()
  expect(requests('GET /me/projects/draft')).toHaveLength(0)
})

it('не разрешает отправить восстановленный проект до загрузки справочника тегов', async () => {
  let ready!: () => void
  const tags = new Promise<void>(resolve => { ready = resolve })
  const { user, requests } = await visit(draftPath, { ...draft(5), 'GET /tags': async () => { await tags; return wizard['GET /tags'] } })
  const submit = await screen.findByRole('button', { name: submitLabel })
  expect(submit).toBeDisabled()
  await user.click(submit)
  expect(requests('POST /projects')).toHaveLength(0)
  await act(async () => { ready(); await tags })
  await waitFor(() => expect(submit).toBeEnabled())
  expect(requests('POST /projects')).toHaveLength(0)
  await user.click(submit)
  await waitFor(() => expect(requests('POST /projects')).toHaveLength(1))
})

it('повторяет автосохранение после ошибки и предупреждает перед закрытием вкладки', async () => {
  const { requests, routes } = await visit(draftPath, { ...draft(1), [putDraft]: failure(500) })
  await screen.findByRole('radio', { name: 'Веб' })
  vi.useFakeTimers()
  const input = screen.getByDisplayValue(meta.title)
  fill(input, 'Первая редакция')
  await act(() => vi.advanceTimersByTimeAsync(2000))
  fill(input, 'Последняя редакция')
  await act(() => vi.advanceTimersByTimeAsync(2999))
  expect(requests(putDraft)).toHaveLength(0)
  await act(() => vi.advanceTimersByTimeAsync(5))
  expect(screen.getByText('Ошибка сохранения. Повторяем...')).toBeVisible()
  expect(window.dispatchEvent(new Event('beforeunload', { cancelable: true }))).toBe(false)
  routes[putDraft] = null
  await act(() => vi.advanceTimersByTimeAsync(5005))
  expect(screen.getByText('Сохранено')).toBeVisible()
  expect(window.dispatchEvent(new Event('beforeunload', { cancelable: true }))).toBe(true)
  expect(requests(putDraft)).toHaveLength(2)
  expect(requests(putDraft)[1].body).toMatchObject({ meta: { title: 'Последняя редакция' } })
  expect(requests(putDraft)[0].body).toEqual(requests(putDraft)[1].body)
})

const originalProject = {
  ...study, meta, prdMeta: prd, status: 'NeedsRework',
  repository: [{ platformId: 'repo', name: 'Git', url: repository.link }],
  taskTracker: [{ platformId: 'tracker', name: 'Доска', url: tracker.link }]
}
const editing = {
  ...wizard,
  'GET /projects/project1': originalProject,
  'GET /projects/project1/review': { comment: 'Уточните название' },
  'PATCH /projects/project1': { ...originalProject, meta: { ...meta, title: meta.title + ' ТПУ' } },
  'POST /projects/project1/status/Pending': null
}

async function editProject(routes = {}) {
  const page = await visit(editPath, { ...editing, ...routes })
  const title = await screen.findByDisplayValue(meta.title)
  await screen.findByRole('radio', { name: 'Веб' })
  expect(screen.queryByText('Сохранить черновик')).toBeNull()
  fill(title, meta.title + ' ТПУ')
  await page.user.click(screen.getByRole('button', { name: 'Проверка информации' }))
  await page.user.click(await screen.findByText(submitLabel))
  return page
}

it('сохраняет только правку названия и повторяет модерацию без второго PATCH', async () => {
  const status = 'POST /projects/project1/status/Pending'
  const { user, requests, routes } = await editProject({ [status]: failure(503) })
  expect(await screen.findByRole('alert')).toHaveTextContent('Изменения сохранены')
  expect(requests('DELETE /me/projects/draft')).toHaveLength(0)
  routes[status] = null
  await user.click(screen.getByText('Отправить повторно'))
  await waitFor(() => expect(requests(status)).toHaveLength(2))
  expect(requests('PATCH /projects/project1')).toHaveLength(1)
  expect(requests('POST /projects')).toHaveLength(0)
})

it.each([
  [403, 'FORBIDDEN_EDIT_FIELD', /поля недоступны/],
  [403, 'INSUFFICIENT_PERMISSIONS', /Недостаточно прав для сохранения/],
  [500, 'INTERNAL_ERROR', /Не удалось сохранить изменения/]
] as const)('оставляет проект на доработке при отказе PATCH %s %s', async (status, code, message) => {
  const { requests } = await editProject({ 'PATCH /projects/project1': failure(status, { code }) })
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(requests('POST /projects/project1/status/Pending')).toHaveLength(0)
})

it('открывает сохранённый шаг из карточки черновика в кабинете наставника', async () => {
  const { user, router } = await visit('/', {
    ...home, ...draft(2),
    'GET /partners/partner1': { id: 'partner1', name: 'Лаборатория' },
    'GET /me/projects/managed': emptyProjects
  })
  expect(await screen.findByText('Черновик проекта')).toBeVisible()
  expect(await screen.findByText('Лаборатория')).toBeVisible()
  expect(screen.getByText('Заполнен на 100%')).toBeVisible()
  await user.click(screen.getByText('Узнать подробнее'))
  expect(await screen.findByText('Оценивание работы участников')).toBeVisible()
  await user.click(screen.getByText('Понятно'))
  await user.click(screen.getByText('Продолжить заполнять'))
  expect(await screen.findByDisplayValue(prd.prerequisites)).toBeVisible()
  expect(router.state.location.search).toBe('?draft=true')
})

it('возвращает из сводки бизнес-проекта к редактированию PRD и обновляет её перед публикацией', async () => {
  const details = {
    ...prd, productVision: meta.description, businessGoal: meta.description,
    audience: [{ title: 'Студенты', description: requirements[0], minAge: 18, maxAge: 23 }],
    functional: requirements, nonFunctional: requirements, businessMetrics: requirements,
    problemStatement: meta.description, projectPlan: [meta.description, meta.description]
  }
  const { user, requests } = await visit(draftPath, draft(5, { type: 'Real', prdMeta: details }))
  const field = await screen.findByText('Product vision')
  expect(screen.getByText('Бизнес метрики')).toBeVisible()
  expect(screen.getByText('План проекта')).toBeVisible()
  await user.click(within(field.parentElement!).getByRole('button'))
  const updated = meta.description + ' Вторая версия.'
  fill(await screen.findByPlaceholderText('Стратегическое описание продукта'), updated)
  await user.click(screen.getByRole('button', { name: 'Проверка информации' }))
  expect(await screen.findByText(updated)).toBeVisible()
  await user.click(screen.getByText(submitLabel))
  await waitFor(() => expect(requests('POST /projects')[0]?.body).toMatchObject({
    type: 'Real', prdMeta: { ...details, productVision: updated }
  }))
})

it('при правке названия передаёт обязательный для PATCH тип проекта без остальных полей', async () => {
  const { requests } = await editProject()
  await waitFor(() => expect(requests('POST /projects/project1/status/Pending')).toHaveLength(1))
  expect(requests('PATCH /projects/project1').map(r => r.body)).toEqual([{
    title: meta.title + ' ТПУ', type: 'Study'
  }])
})

it('ограничивает возраст в целевой аудитории и сохраняет только оставшийся сегмент и требования', async () => {
  const people = ['Учащиеся', 'Сотрудники'].map(title => ({
    title, description: meta.description, minAge: 18, maxAge: 35
  }))
  const { user, requests } = await visit(draftPath, draft(2, {
    type: 'Case', prdMeta: { ...prd, audience: people, functional: [...requirements, 'Лишнее'], problemStatement: meta.description }
  }))
  await screen.findByDisplayValue('Сотрудники')
  await user.click(screen.getAllByRole('button', { name: 'Удалить' })[0])
  expect(screen.queryByDisplayValue('Учащиеся')).toBeNull()
  const [minimum, maximum] = screen.getAllByRole('spinbutton')
  fill(minimum, '-3')
  fill(maximum, '110')
  expect(minimum).toHaveValue(0)
  expect(maximum).toHaveValue(100)
  const extra = screen.getByDisplayValue('Лишнее')
  await user.click(within(extra.parentElement!.parentElement!.parentElement!).getByRole('button'))
  expect(screen.queryByPlaceholderText('Пункт 3')).toBeNull()
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    prdMeta: { functional: requirements, audience: [{ ...people[1], minAge: 0, maxAge: 100 }] }
  }))
})

it('снимает обязательность у копии компетенции, не меняя оригинал', async () => {
  const { user, requests } = await visit(draftPath, draft(3))
  const menu = (index: number) => within(screen.getAllByText('Обязательная компетенция')[index].parentElement!.parentElement!)
    .getByRole('button', { name: '' })
  await screen.findByText('Обязательная компетенция')
  await user.click(menu(0))
  await user.click(await screen.findByText('Дублировать компетенцию'))
  expect(screen.getAllByRole('checkbox')).toHaveLength(2)
  await user.click(screen.getAllByText('Обязательная компетенция')[1])
  expect(screen.getAllByRole('checkbox')[0]).toBeChecked()
  expect(screen.getAllByRole('checkbox')[1]).not.toBeChecked()
  await user.click(menu(0))
  await user.click(await screen.findByText('Удалить компетенцию'))
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    roles: [{ roleTypeId: 'dev', minPlacesCount: 0, skills: [{ id: 'ts' }] }]
  }))
})

it.each([meta.title + ' Томск', meta.title])('сохраняет новые правки перед повторной отправкой на модерацию — %s', async nextTitle => {
  const status = 'POST /projects/project1/status/Pending'
  // GET may still show the old title when PATCH has already returned the new card.
  const { user, requests, routes, calls } = await editProject({ [status]: failure(503) })
  expect(await screen.findByRole('alert')).toHaveTextContent('Изменения сохранены')
  const field = screen.getByText('Название проекта')
  await user.click(within(field.parentElement!).getByRole('button'))
  fill(await screen.findByDisplayValue(meta.title + ' ТПУ'), nextTitle)
  routes[status] = null
  await user.click(screen.getByRole('button', { name: 'Проверка информации' }))
  expect(await screen.findByText(nextTitle)).toBeVisible()
  routes['PATCH /projects/project1'] = { ...originalProject, meta: { ...meta, title: nextTitle } }
  expect(screen.queryByRole('alert')).toBeNull()
  await user.click(screen.getByRole('button', { name: submitLabel }))
  await waitFor(() => expect(requests(status)).toHaveLength(2))
  const changes = calls.filter(r => r.key.startsWith('PATCH ') || r.key === status)
  expect(changes.map(r => r.key)).toEqual(['PATCH /projects/project1', status, 'PATCH /projects/project1', status])
  expect(changes[2].body).toMatchObject({ title: nextTitle })
})

it.each(['Case', 'Real'])('останавливает переход к компетенциям при незаполненных требованиях %s', async type => {
  const { user, requests } = await visit(draftPath, draft(2, {
    type, prdMeta: {
      ...prd, productVision: '', businessGoal: '', problemStatement: '', functional: ['', ''],
      nonFunctional: ['', ''], businessMetrics: ['', ''], projectPlan: [''],
      audience: [{ title: '', description: '', minAge: 18, maxAge: 35 }]
    }
  }))
  await user.click(await screen.findByText(next))
  expect(await screen.findByText('Укажите название')).toBeVisible()
  expect(screen.getAllByText(/Минимум \d+ символов/).length).toBeGreaterThan(1)
  expect(screen.queryByText('Компетенции проекта')).toBeNull()
  expect(requests('POST /projects')).toHaveLength(0)
})

it.each([
  { reason: 'недоступен', response: failure(503) },
  { reason: 'не содержит тегов', response: [{ groupId: 'tech', groupName: 'Технологии', tags: [] }] },
  { reason: 'пуст', response: [] }
])('блокирует отправку, когда справочник тегов $reason, с возможностью сохранить черновик', async ({ response }) => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const { user, requests } = await visit(draftPath, { ...draft(5), 'GET /tags': response })
  await screen.findByText('01.02.2028')
  expect(screen.getByRole('button', { name: submitLabel })).toBeDisabled()
  expect(await screen.findByRole('alert')).toHaveTextContent(/тег/i)
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft)).toHaveLength(1))
  expect(requests('POST /projects')).toHaveLength(0)
})

it('без изменений отправляет проект на повторную модерацию без пустого PATCH', async () => {
  const { user, requests } = await visit(editPath, editing)
  await screen.findByDisplayValue(meta.title)
  await screen.findByRole('radio', { name: 'Веб' })
  await user.click(screen.getByRole('button', { name: 'Проверка информации' }))
  await user.click(await screen.findByText(submitLabel))
  await waitFor(() => expect(requests('POST /projects/project1/status/Pending')).toHaveLength(1))
  expect(requests('PATCH /projects/project1')).toHaveLength(0)
})

it('при редактировании ждёт проект и возвращает на платформу без создания черновика', async () => {
  let load!: (value: typeof originalProject) => void
  const project = new Promise<typeof originalProject>(resolve => { load = resolve })
  const { user, requests } = await visit(editPath, { ...editing, 'GET /projects/project1': () => project })
  const loading = await screen.findByText('Редактирование проекта — Загрузка…')
  expect(loading).toBeVisible()
  expect(screen.queryByText(submitLabel)).not.toBeInTheDocument()
  await act(async () => {
    load(originalProject)
    await project
  })
  expect(await screen.findByDisplayValue(meta.title)).toBeVisible()
  expect(loading).not.toBeInTheDocument()
  await user.click(screen.getByText('Моя платформа', { selector: 'p' }))
  expect(go).toHaveBeenCalledWith(-1)
  expect(requests(putDraft)).toHaveLength(0)
  expect(requests('PATCH /projects/project1')).toHaveLength(0)
})

it('после загрузки черновика позволяет переходить по заполненным шагам и вернуться к выбору типа', async () => {
  let load!: (value: object) => void
  const pending = new Promise<object>(resolve => { load = resolve })
  const { user, requests } = await visit(draftPath, { ...wizard, 'GET /me/projects/draft': () => pending })
  expect(await screen.findByText('Новый проект — Загрузка…')).toBeVisible()
  expect(requests(putDraft)).toHaveLength(0)
  await act(async () => {
    load(draft(1)['GET /me/projects/draft'])
    await pending
  })
  await screen.findByDisplayValue(meta.title)
  const step = (name: string) => user.click(within(screen.getByText('Создание проекта').closest('aside')!).getByText(name))
  await step('Требования к продукту')
  expect(await screen.findByDisplayValue(prd.projectGoal)).toBeVisible()
  await step('Компетенции')
  expect(await screen.findByText('TypeScript')).toBeVisible()
  await step('Даты и ресурсы')
  expect(await screen.findByText('Добавить ключевую точку')).toBeVisible()
  await step('Основная информация')
  expect(await screen.findByDisplayValue(meta.description)).toBeVisible()
  await step('Выбор типа')
  await user.click((await screen.findAllByText('Выбрать'))[0])
  expect(await screen.findByDisplayValue(meta.title)).toBeVisible()
  await user.click(screen.getByText('Выбор типа проекта'))
  expect(await screen.findByText('Выберите тип проекта')).toBeVisible()
  expect(requests('POST /projects')).toHaveLength(0)
})

it('редактирует и удаляет нужную точку после сортировки общих и собственных сроков', async () => {
  const customCheckpoints = [
    { title: 'Второй показ', deadline: '2028-04-03' },
    { title: 'Первый показ', deadline: '2028-03-01' }
  ]
  const { user, requests } = await visit(draftPath, draft(4, { customCheckpoints }))
  await screen.findByText('Защита')
  const actions = (title: string) => within(screen.getByText(title).parentElement!.parentElement!).queryAllByRole('button')
  expect(actions('Защита')).toHaveLength(0)
  await user.click(actions('Первый показ')[0])
  const modal = within(screen.getByRole('dialog'))
  expect(modal.getByRole('textbox')).toHaveValue('Первый показ')
  expect(modal.getByText('2028-03-01')).toBeVisible()
  const date = screen.getByRole('dialog').querySelector<HTMLInputElement>('input[type=date]')!
  expect(date).toHaveAttribute('min', '2028-01-02')
  expect(date).toHaveAttribute('max', '2028-04-30')
  fill(modal.getByRole('textbox'), 'Встреча')
  fill(date, '2028-04-12')
  await user.click(modal.getByText('Сохранить'))
  expect(screen.getByText('12.04.2028')).toBeVisible()
  await user.click(actions('Второй показ')[1])
  expect(screen.queryByText('Второй показ')).not.toBeInTheDocument()
  await user.click(screen.getByText('Сохранить черновик'))
  await waitFor(() => expect(requests(putDraft).at(-1)?.body).toMatchObject({
    checkpoints: points.id, customCheckpoints: [{ title: 'Встреча', deadline: '2028-04-12' }]
  }))
})

it('при потере сети предупреждает до успешного сохранения следующей редакции', async () => {
  const { routes, requests } = await visit(draftPath, { ...draft(1), [putDraft]: () => {
    throw Object.assign(new Error('offline'), { code: 'ERR_NETWORK' })
  } })
  await screen.findByRole('radio', { name: 'Веб' })
  const field = screen.getByDisplayValue(meta.title)
  vi.useFakeTimers()
  fill(field, meta.title + ' 1')
  await act(() => vi.advanceTimersByTimeAsync(3005))
  expect(screen.getByText(/Нет соединения/)).toBeVisible()
  expect(window.dispatchEvent(new Event('beforeunload', { cancelable: true }))).toBe(false)
  routes[putDraft] = null
  fill(field, meta.title + ' 2')
  await act(() => vi.advanceTimersByTimeAsync(3005))
  expect(requests(putDraft).at(-1)?.body).toMatchObject({ meta: { title: meta.title + ' 2' } })
  expect(screen.getByText('Сохранено')).toBeVisible()
  expect(window.dispatchEvent(new Event('beforeunload', { cancelable: true }))).toBe(true)
})

it.each([
  { type: 'Case', entry: 'Цель проекта' },
  { type: 'Real', entry: 'Бизнес цель' }
])('открывает требования через «$entry» и переносит правки из сводки в заявку $type', async ({ type, entry }) => {
  const common = {
    ...prd, functional: requirements, problemStatement: meta.description,
    audience: [{ title: 'Студенты', description: requirements[0], minAge: 18, maxAge: 23 }]
  }
  const details = type === 'Real' ? {
    ...common, productVision: meta.description, businessGoal: meta.description,
    nonFunctional: requirements, businessMetrics: requirements, projectPlan: [meta.description, meta.description]
  } : common
  const { user, requests } = await visit(draftPath, draft(5, { type, prdMeta: details }))
  const edit = async (label: string) => {
    const field = await screen.findByText(label)
    await user.click(within(field.parentElement!).getByRole('button'))
  }
  const preview = () => user.click(screen.getByRole('button', { name: 'Проверка информации' }))
  const nextGoal = meta.description + ' Учитываем время перехода между зданиями.'
  const background = prd.prerequisites + ' Часть занятий проходит в других корпусах.'
  const problem = meta.description + ' Требуется показать доступные входы.'
  const benefit = meta.description + ' Сокращаем число обращений в справочную.'
  await edit(entry)
  fill(await screen.findByPlaceholderText('Главный результат проекта'), nextGoal)
  if (type === 'Real') fill(screen.getByPlaceholderText(/Коммерческая или стратегическая выгода/), benefit)
  await preview()
  expect(await screen.findByText(nextGoal)).toBeVisible()
  await edit('Предпосылки')
  fill(await screen.findByPlaceholderText(/Текущая ситуация/), background)
  await preview()
  expect(await screen.findByText(background)).toBeVisible()
  await edit('Постановка задачи')
  fill(await screen.findByPlaceholderText('Дополнительные вводные данные'), problem)
  await preview()
  expect(await screen.findByText(problem)).toBeVisible()
  expect(requests('POST /projects')).toHaveLength(0)
  await user.click(screen.getByText(submitLabel))
  await waitFor(() => expect(requests('POST /projects').map(r => r.body)).toMatchObject([{
    type, prdMeta: {
      projectGoal: nextGoal, prerequisites: background, problemStatement: problem,
      functional: requirements, audience: common.audience,
      ...(type === 'Real' && { businessGoal: benefit })
    }
  }]))
})
