// @vitest-environment jsdom
import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { failure, role } from '@tpu/test-utils'
import { catalog, emptyProjects, guest, projectDetails, study, visit } from './app'
import { queryClient } from '@/shared/api'
import { competenciesQueryKeys } from '@/entities/competency'
import { projectQueryKeys } from '@/entities/project'

it('перенаправляет гостя в открытый каталог и загружает карточки без профиля', async () => {
  const { requests, router } = await visit('/', { ...catalog, ...guest })
  expect(await screen.findByText(study.meta.title)).toBeVisible()
  expect(router.state.location.pathname).toBe('/projects/recruitment')
  expect(requests('GET /users/me')).toHaveLength(0)
  expect(requests('GET /projects')[0].params).toMatchObject({ limit: 20, offset: 0 })
})

it('объединяет формат, тег и компетенцию, передаёт повторяющиеся ключи и сбрасывает поиск', async () => {
  const { user, requests } = await visit('/projects', {
    ...catalog,
    'GET /projects': ({ params }) => params.q ? emptyProjects : { hits: [study], total: 1 }
  })
  await screen.findByText(study.meta.title)
  const filter = (name: string) => screen.getByRole('button', { name })
  await user.click(filter('Учебный'))
  await user.click(filter('Кейсовый'))
  await user.click(filter('Веб'))
  await user.click(filter('Разработчик'))
  await user.type(screen.getByPlaceholderText('Вводите инфо о проекте'), '  ТПУ ')
  expect(await screen.findByText('Нет подходящих проектов')).toBeVisible()
  const request = requests('GET /projects').at(-1)!
  expect(request.params).toMatchObject({
    q: 'ТПУ', projectType: ['Study', 'Case'], tagId: ['web'], roleTypeId: ['dev'], offset: 0
  })
  const params = new URL(request.url, window.location.origin).searchParams
  expect(params.getAll('projectType')).toEqual(['Study', 'Case'])
  expect(params.getAll('status')).toEqual(['Recruiting', 'RecruitmentCompleted'])
  await user.click(screen.getAllByText('Сбросить все фильтры').at(-1)!)
  expect(await screen.findByText(study.meta.title)).toBeVisible()
  expect(filter('Учебный')).toHaveAttribute('aria-pressed', 'false')
  expect(screen.getByPlaceholderText('Вводите инфо о проекте')).toHaveValue('')
})

it('переключает сортировку, сохраняет фильтры и сбрасывает страницу при смене вкладки', async () => {
  const { user, requests } = await visit('/projects/recruitment', {
    ...catalog,
    'GET /projects': { hits: [{ ...study, roles: [role, { ...role, roleId: 'qa', relevance: 0.9 }] }], total: 62 }
  })
  await screen.findByText(study.meta.title)
  await user.click(screen.getByText('Новые'))
  await user.click(await screen.findByText('Старые'))
  const last = () => requests('GET /projects').at(-1)?.params
  await waitFor(() => expect(last()?.sort).toBe('created_asc'))
  await user.click(screen.getByRole('switch'))
  await waitFor(() => expect(last()?.sort).toBe('relevance'))
  await user.click(screen.getByRole('button', { name: 'Реальный' }))
  await user.click(await screen.findByText('2', { selector: 'li' }))
  await waitFor(() => expect(last()?.offset).toBe(20))
  await user.click(screen.getByText('В работе'))
  expect(await screen.findByText('Проекты в работе')).toBeVisible()
  await waitFor(() => expect(last()).toMatchObject({ status: ['InProgress'], offset: 0, projectType: ['Real'] }))
})

it('показывает загрузку, ошибку и повторно получает выдачу', async () => {
  let finish!: (value: unknown) => void
  const load = new Promise(resolve => { finish = resolve })
  const { user, routes } = await visit('/projects/in-progress', { ...catalog, 'GET /projects': () => load })
  expect(document.querySelector('[aria-busy="true"]')).toBeInTheDocument()
  finish(failure(503))
  expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить проекты')
  routes['GET /projects'] = { hits: [study], total: 1 }
  await user.click(screen.getByText('Повторить попытку'))
  expect(await screen.findByText(study.meta.title)).toBeVisible()
})

it('откатывает оптимистичное избранное при ошибке и не открывает проект', async () => {
  const key = 'POST /projects/project1/like'
  const detail = projectQueryKeys.details(study.id)
  queryClient.setQueryData(detail, { id: study.id, liked: false })
  let finish!: (value: unknown) => void
  const pending = new Promise(resolve => { finish = resolve })
  const { user, requests, router } = await visit('/projects/recruitment', { ...catalog, [key]: () => pending })
  const toggle = await screen.findByLabelText(/Добавить проект/)
  await user.click(toggle)
  await waitFor(() => expect(toggle).toHaveAttribute('aria-pressed', 'true'))
  expect(queryClient.getQueryData(detail)).toMatchObject({ liked: true })
  expect(requests(key)).toHaveLength(1)
  await act(async () => { finish(failure(500)); await pending })
  await waitFor(() => expect(toggle).toHaveAttribute('aria-pressed', 'false'))
  expect(toggle).toBeEnabled()
  expect(queryClient.getQueryData(detail)).toMatchObject({ liked: false })
  expect(router.state.location.pathname).toBe('/projects/recruitment')
})

it('удаляет из избранного и перечитывает список', async () => {
  const { user, requests, routes } = await visit('/projects/recruitment', {
    ...catalog, 'GET /projects': { hits: [{ ...study, isLikedByMe: true }], total: 1 },
    'DELETE /projects/project1/like': null
  })
  const toggle = await screen.findByLabelText(/Убрать проект/)
  routes['GET /projects'] = catalog['GET /projects']
  await user.click(toggle)
  expect(await screen.findByLabelText(/Добавить проект/)).toBeEnabled()
  expect(requests('DELETE /projects/project1/like')).toHaveLength(1)
  expect(requests('GET /projects')).toHaveLength(2)
})

it('открывает мобильные фильтры и закрывает их жестом, меняет страницу и выполняет поиск', async () => {
  const { user, requests } = await visit('/projects/in-progress', {
    ...catalog, 'GET /projects': { hits: [study], total: 170 }
  }, 390)
  await screen.findByText(study.meta.title)
  await user.click(screen.getByLabelText('Фильтры'))
  expect(document.body.style.overflow).toBe('hidden')
  const target = screen.getAllByRole('button', { name: 'Реальный' })[0]
  await user.click(target)
  fireEvent.touchStart(target, { touches: [{ clientY: 10 }] })
  fireEvent.touchMove(target, { touches: [{ clientY: 170 }] })
  fireEvent.touchEnd(target)
  expect(document.body.style.overflow).toBe('')
  await user.click((await screen.findAllByText('2', { selector: 'li' })).at(-1)!)
  await waitFor(() => expect(requests('GET /projects').at(-1)?.params.offset).toBe(20))
  await user.type(screen.getByPlaceholderText('Вводите инфо о проекте'), ' Томск')
  await waitFor(() => expect(requests('GET /projects').at(-1)?.params).toMatchObject({
    q: 'Томск', projectType: ['Real'], offset: 0
  }))
  await user.click(screen.getByLabelText('Уведомления'))
  expect(await screen.findByText('Приглашений пока нет')).toBeVisible()
})

it.each([true, false])('блокирует встречный запрос, пока изменение избранного не подтверждено, исходное состояние = %s', async liked => {
  let finish!: () => void
  const pending = new Promise<void>(resolve => { finish = resolve })
  const action = (liked ? 'DELETE' : 'POST') + ' /projects/project1/like'
  const opposite = (liked ? 'POST' : 'DELETE') + ' /projects/project1/like'
  const { user, requests } = await visit('/projects/recruitment', {
    ...catalog, 'GET /projects': { hits: [{ ...study, isLikedByMe: liked }], total: 1 },
    [action]: () => pending, [opposite]: null
  })
  const button = await screen.findByLabelText(liked ? /Убрать проект/ : /Добавить проект/)
  await user.click(button)
  await screen.findByLabelText(liked ? /Добавить проект/ : /Убрать проект/)
  expect(button).toBeDisabled()
  await user.click(button)
  await act(async () => { finish(); await pending })
  await waitFor(() => expect(button).toBeEnabled())
  expect(requests(action)).toHaveLength(1)
  expect(requests(opposite)).toHaveLength(0)
})

function filterPanel() {
  return screen.getByRole('button', { name: 'Учебный' }).closest('aside')!.parentElement!.closest('aside')!
}

it('синхронизирует прокрутку каталога с фильтрами в обе стороны', async () => {
  await visit('/projects/recruitment', catalog)
  const list = (await screen.findByText(study.meta.title)).closest('section')!
  const filters = filterPanel()
  fireEvent.scroll(list, { target: { scrollTop: 140 } })
  expect(filters.scrollTop).toBe(140)
  fireEvent.scroll(filters)
  fireEvent.scroll(filters, { target: { scrollTop: 44 } })
  expect(list.scrollTop).toBe(44)
  fireEvent.scroll(list)
  fireEvent.scroll(list, { target: { scrollTop: 0 } })
  expect(filters.scrollTop).toBe(0)
})

it.each(['items', 'data', 'roleTypes', 'competencies'])('берёт идентификатор компетенции из поля %s справочника', async key => {
  const { requests, user } = await visit('/projects/recruitment', {
    ...catalog, 'GET /role-types': { [key]: [{ roleTypeId: 'qa', roleTypeName: 'Тестировщик' }] }
  })
  await user.click(await screen.findByRole('button', { name: 'Тестировщик' }))
  await waitFor(() => expect(requests('GET /projects').at(-1)?.params.roleTypeId).toEqual(['qa']))
})

it.each([
  { reason: 'нет ответа', body: failure(503) },
  { reason: 'ошибочный формат', body: { items: 'нет данных' } }
])('оставляет каталог и фильтр типов доступными без справочника компетенций ($reason)', async ({ body }) => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const { requests, user } = await visit('/projects/recruitment', { ...catalog, 'GET /role-types': body })
  await waitFor(() => expect(queryClient.getQueryData(competenciesQueryKeys.all)).toEqual([]))
  expect(await screen.findByText(study.meta.title)).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Разработчик' })).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Учебный' }))
  await waitFor(() => expect(requests('GET /projects').at(-1)?.params.projectType).toEqual(['Study']))
})

it.each([1280, 390])('восстанавливает позицию каталога после возврата по истории при ширине %i', async width => {
  const { user, router } = await visit('/projects/recruitment', {
    ...catalog, ...projectDetails, 'GET /me/projects/applied': emptyProjects
  }, width)
  const title = await screen.findByText(study.meta.title)
  const list = title.closest('section')!
  const scrollContainer = width === 390 ? list.parentElement! : list
  fireEvent.scroll(scrollContainer, { target: { scrollTop: 248 } })
  await user.click(title)
  await screen.findByText(width === 390 ? 'Выбрать компетенцию' : 'Поделиться проектом')
  vi.spyOn(HTMLElement.prototype, 'scrollTo').mockImplementation(function (this: HTMLElement, options?: ScrollToOptions | number, y?: number) {
    this.scrollTop = (typeof options === 'number' ? y : options?.top) ?? 0
  })
  await act(async () => { await router.navigate(-1) })
  const newList = (await screen.findByText(study.meta.title)).closest('section')!
  const restored = width === 390 ? newList.parentElement! : newList
  await waitFor(() => expect(restored.scrollTop).toBe(248))
  if (width !== 390) expect(filterPanel().scrollTop).toBe(248)
  fireEvent.scroll(restored, { target: { scrollTop: 0 } })
})
