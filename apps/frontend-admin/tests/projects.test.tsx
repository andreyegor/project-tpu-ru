// @vitest-environment jsdom
import { screen, waitFor } from '@testing-library/react'
import { failure, project, studentCard } from '@tpu/test-utils'
import { expect, it } from 'vitest'
import { visit } from './app'

const path = '/projects/project1'
const detail = {
  'GET /projects/project1': {
    ...project, status: 'Pending', customCheckpoints: [{ title: 'Демо', deadline: '2028-03-08' }]
  },
  'GET /projects/project1/team': [studentCard],
  'GET /projects/project1/review': { comment: 'Нужны подробности' }
}

it('синхронизирует фильтры с адресом и запросом, открывает карточку и возвращается к списку', async () => {
  const { user, router, requests } = await visit('/projects', {
    ...detail, 'GET /projects': { hits: [project], total: 14 }
  })
  await screen.findByTitle(project.meta.title)
  await user.selectOptions(screen.getByLabelText('Фильтр по статусу'), 'recruiting')
  await user.selectOptions(screen.getByLabelText('Фильтр по типу'), 'Study')
  await user.type(screen.getByPlaceholderText('Найти проект...'), 'КАРТА')
  await waitFor(() => expect(requests('GET /projects').at(-1)?.params).toMatchObject({
    q: 'карта', status: 'Recruiting', projectType: 'Study', offset: 0
  }))
  expect(router.state.location.search).toContain('status=recruiting')
  await user.click(await screen.findByTitle(project.meta.title))
  expect(await screen.findByText('Нужны подробности')).toBeVisible()
  expect(screen.getByText('Петров Иван')).toHaveAttribute('href', '/user/2')
  expect(screen.getByText('1/3')).toBeVisible()
  expect(screen.getByText('Демо (custom)')).toBeVisible()
  expect(screen.getByText('TypeScript')).toBeVisible()
  expect(screen.getByText('Лаборатория')).toBeVisible()
  await user.click(screen.getByText('К списку проектов'))
  expect(await screen.findByTitle(project.meta.title)).toBeVisible()
  expect(router.state.location.pathname).toBe('/projects')
})

it.each(['needsrework', 'rejected'])('требует текст модерации для статуса %s', async status => {
  const apiStatus = status === 'rejected' ? 'Rejected' : 'NeedsRework'
  const key = 'POST ' + path + '/status/' + apiStatus
  const { user, requests, routes } = await visit(path, { ...detail, [key]: null })
  await user.selectOptions(await screen.findByRole('combobox'), status)
  const comment = screen.getByPlaceholderText('Комментарий модератора')
  await user.type(comment, ' ')
  await user.click(screen.getByText('Обновить статус'))
  expect(screen.getByText('Для этого статуса нужен комментарий')).toBeVisible()
  expect(requests(key)).toHaveLength(0)
  routes['GET ' + path] = { ...project, status: apiStatus }
  routes['GET ' + path + '/review'] = { comment: 'Приложите план' }
  await user.type(comment, 'Приложите план ')
  await user.click(screen.getByText('Обновить статус'))
  expect(await screen.findByText('Приложите план', { selector: 'p' })).toBeVisible()
  expect(requests(key).map(r => r.body)).toEqual([{ comment: 'Приложите план' }])
  expect(comment).toHaveValue('')
  expect(screen.getByRole('combobox')).toHaveValue(status)
})

it('снимает и включает продвижение с повторным чтением карточки', async () => {
  const key = 'PATCH ' + path + '/promoted'
  const { user, requests, routes } = await visit(path, { ...detail, [key]: null })
  const promote = await screen.findByText('Продвинуть')
  routes['GET ' + path] = { ...project, isPromoted: true }
  await user.click(promote)
  const cancel = await screen.findByText('Снять promo')
  routes['GET ' + path] = project
  await user.click(cancel)
  expect(await screen.findByText('Продвижение снято')).toBeVisible()
  expect(requests(key).map(r => r.body)).toEqual([{ isPromoted: true }, { isPromoted: false }])
})

it.each([
  { action: 'Удалить', key: 'DELETE /projects/project1/team/2', message: 'Участник удалён из команды' },
  { action: 'Разблокировать timesheet', key: 'POST /admin/projects/project1/unblock', message: 'Timesheet разблокирован' }
])('$action — допускает отмену, отображает отказ и повторяет запрос по решению оператора', async ({ action, key, message }) => {
  const { user, requests, routes } = await visit(path, { ...detail, [key]: failure(403, { msg: 'Нет прав' }) })
  const start = await screen.findByText(action)
  await user.click(start)
  await user.click(screen.getByText('Нет'))
  expect(requests(key)).toHaveLength(0)
  await user.click(start)
  await user.click(screen.getByText('Да'))
  expect(await screen.findByText(/Нет прав/)).toBeVisible()
  routes[key] = null
  routes['GET /projects/project1/team'] = []
  await user.click(screen.getByText('Да'))
  expect(await screen.findByText(message)).toBeVisible()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(requests(key)).toHaveLength(2)
  if (action === 'Удалить') expect(await screen.findByText('В команде никого нет')).toBeVisible()
})

it('не меняет статус и продвижение локально при отказе сервера', async () => {
  const { user, requests } = await visit(path, {
    ...detail,
    'GET /projects/project1/team': failure(403),
    'GET /projects/project1/review': {},
    'POST /projects/project1/status/Recruiting': failure(409),
    'PATCH /projects/project1/promoted': failure(400)
  })
  expect(await screen.findByText('Не удалось загрузить команду')).toBeVisible()
  expect(screen.getByText('Комментариев нет')).toBeVisible()
  await user.selectOptions(screen.getByRole('combobox'), 'recruiting')
  await user.click(screen.getByText('Обновить статус'))
  expect(await screen.findByText(/Не удалось обновить статус/)).toBeVisible()
  await user.click(screen.getByText('Продвинуть'))
  expect(await screen.findByText(/Не удалось изменить promo/)).toBeVisible()
  expect(requests('POST /projects/project1/status/Recruiting').map(r => r.body)).toEqual([{}])
  expect(requests('GET /projects/project1')).toHaveLength(1)
})

it.each([
  { url: '/projects', response: { total: 0 }, message: 'Проекты не найдены' },
  { url: '/projects', response: failure(500), message: 'Не удалось загрузить проекты' },
  { url: path, response: failure(404), message: 'Проект не найден' }
])('$message', async ({ url, response, message }) => {
  await visit(url, { ...detail, ['GET ' + url]: response })
  expect(await screen.findByText(message)).toBeVisible()
})
