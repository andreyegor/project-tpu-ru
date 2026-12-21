// @vitest-environment jsdom
import { screen, waitFor, within } from '@testing-library/react'
import { failure } from '@tpu/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { complaint, visit } from './app'

const duplicate = failure(409, { code: 'DUPLICATE', msg: 'Уже существует' })
const tagGroup = { groupName: 'Языки', groupId: 'lang' }
const tag = { tagId: 'js', tagName: 'JavaScript', groupId: 'lang' }
const tagRoutes = {
  'GET /tags': [{ ...tagGroup, tags: [tag] }],
  'GET /tag-groups': [tagGroup, { groupName: 'Архив', groupId: 'old' }]
}
const roleRoutes = {
  'GET /role-types': [{ id: 'dev', name: 'Разработчик' }, { id: 'qa', name: 'Тестировщик' }],
  'GET /skills': { skills: [{ skillId: 'go', skillName: 'Go', roleTypeId: 'dev' }] }
}
const platform = { platformId: 'git', name: 'GitLab', category: 'Repository' }
const platformRoutes = { 'GET /platforms': [{ platforms: [platform] }, { category: 'TaskTracker' }] }

describe('Жалобы', () => {
  it.each([
    ['Принять', 'Resolved', 'Принята'],
    ['Отклонить', 'Dismissed', 'Отклонена']
  ])('%s обращение и перечитать список', async (action, status, label) => {
    const { user, requests, routes } = await visit('/settings/complaints', {
      'GET /moderation/complaints': { items: [complaint], total: 1 },
      'PUT /moderation/complaints/c1': null
    })
    expect(await screen.findByText('Спам')).toBeVisible()
    expect(screen.getByText('4')).toHaveAttribute('href', '/user/4')
    expect(screen.getByText('3')).toHaveAttribute('href', '/user/3')
    routes['GET /moderation/complaints'] = { items: [{ ...complaint, status, resolvedBy: 1 }], total: 1 }
    await user.click(screen.getByText(action))
    expect(await screen.findByText(label)).toBeVisible()
    expect(requests('PUT /moderation/complaints/c1')).toMatchObject([{ body: { status } }])
    expect(screen.queryByText(action)).not.toBeInTheDocument()
  })

  it('оставляет решение доступным после ошибки и позволяет закрыть уведомление', async () => {
    const { user } = await visit('/settings/complaints', {
      'GET /moderation/complaints': { items: [complaint], total: 1 },
      'PUT /moderation/complaints/c1': failure(403, { msg: 'Нет прав' })
    })
    await user.click(await screen.findByText('Принять'))
    const message = await screen.findByText(/Не удалось обновить жалобу: Нет прав/)
    await user.hover(message)
    await user.unhover(message)
    await user.click(message)
    expect(message).not.toBeInTheDocument()
    expect(screen.getByText('Отклонить')).toBeEnabled()
  })
})

it.each([
  ['/settings/partners', { 'GET /partners': { total: 0 } }, 'Партнёров пока нет'],
  ['/settings/partners', { 'GET /partners': failure(500) }, 'Не удалось загрузить партнёров'],
  ['/settings/checkpoints', { 'GET /projects/checkpoints': { total: 0, checkpoints: [] } }, 'Чекпоинтов пока нет'],
  ['/settings/checkpoints', { 'GET /projects/checkpoints': failure(500) }, 'Не удалось загрузить чекпоинты'],
  ['/settings/complaints', { 'GET /moderation/complaints': { total: 0 } }, 'Жалоб нет'],
  ['/settings/platforms', { 'GET /platforms': [] }, 'Платформ пока нет'],
  ['/settings', { 'GET /tags': [], 'GET /tag-groups': [] }, 'Тегов пока нет'],
  ['/roles', { 'GET /role-types': [], 'GET /skills': [] }, 'Компетенций пока нет'],
  ['/settings/complaints', { 'GET /moderation/complaints': failure(503) }, 'Не удалось загрузить жалобы'],
  ['/settings/platforms', { 'GET /platforms': failure(503) }, 'Не удалось загрузить платформы'],
  ['/settings/tags', { 'GET /tags': failure(503), 'GET /tag-groups': failure(503) }, 'Не удалось загрузить теги'],
  ['/roles', { 'GET /role-types': failure(503), 'GET /skills': [] }, 'Не удалось загрузить компетенции'],
] as const)('показывает состояние выдачи $2', async (path, routes, text) => {
  const { user } = await visit(path, routes)
  expect(await screen.findByText(text)).toBeVisible()
  if (path === '/settings/tags' || path === '/settings') {
    await user.click(screen.getByText('Выберите группу'))
    expect(await screen.findByText(path === '/settings' ? 'Групп пока нет' : 'Не удалось загрузить группы')).toBeVisible()
  }
})

it('после перехода со старого адреса меняет компетенцию мышью и клавиатурой', async () => {
  const { user, requests, router } = await visit('/settings/project-roles', {
    ...roleRoutes, 'GET /skills': ({ params }) => params.roleType === 'qa' ? [] : roleRoutes['GET /skills']
  })
  expect(await screen.findByText('Go')).toBeVisible()
  expect(router.state.location.pathname).toBe('/roles')
  const qa = screen.getByText('Тестировщик')
  await user.click(qa)
  expect(await screen.findByText('Скиллов нет')).toBeVisible()
  screen.getByRole('button', { name: 'Разработчик' }).focus()
  await user.keyboard('{Enter}')
  expect(await screen.findByText('Go')).toBeVisible()
  expect(requests('GET /skills').map(r => r.params.roleType)).toEqual(expect.arrayContaining(['qa', 'dev']))
})

const dictionaries = [
  {
    path: '/settings/platforms', routes: platformRoutes, name: 'GitLab', field: 'Название',
    endpoint: '/platforms', id: 'git', result: { platformId: 'p' },
    create: { name: 'Новое', category: 'TaskTracker' },
    edit: { ...platform, name: 'Новое', category: 'OtherPlatforms' }
  },
  {
    path: '/settings/tags', routes: tagRoutes, name: 'Языки', field: 'Имя группы',
    endpoint: '/tag-groups', id: 'lang', result: { groupId: 'g' },
    create: { groupName: 'Новое' }, edit: { ...tagGroup, groupName: 'Новое' }
  },
  {
    path: '/settings/tags', routes: tagRoutes, name: 'JavaScript', field: 'Имя тега',
    endpoint: '/tags', id: 'js', result: { tagId: 't' },
    create: { tagName: 'Новое', groupId: 'old' }, edit: { ...tag, tagName: 'Новое', groupId: 'old' }
  },
  {
    path: '/roles', routes: roleRoutes, name: 'Тестировщик', field: 'Название роли',
    endpoint: '/role-types', id: 'qa', result: { roleTypeId: 'r' },
    create: { name: 'Новое' }, edit: { id: 'qa', name: 'Новое' }
  },
  {
    path: '/roles', routes: roleRoutes, name: 'Go', field: 'Название скилла',
    endpoint: '/skills', id: 'go', result: { skillId: 's' },
    create: { skillName: 'Новое', roleTypeId: 'dev' },
    edit: { skillName: 'Новое', roleTypeId: 'dev', skillId: 'go' }
  }
]

// The edit icon and delete button have no accessible names. Scope them to the named row.
async function actions(name: string) {
  const label = await screen.findByText(name)
  const row = label.closest('div:has(svg):has(button)')
  if (!row) throw new Error('Нет действий для ' + name)
  return { edit: row.querySelector('svg')!, remove: row.querySelector('button')! }
}

describe.each(dictionaries)('$endpoint', ({ path, routes, name, field, endpoint, id, result, create, edit }) => {
  it('сохраняет ввод при конфликте, после повторной отправки очищает форму', async () => {
    const key = 'POST ' + endpoint
    const app = await visit(path, { ...routes, [key]: duplicate })
    const { user } = app
    await screen.findByText(name)
    const input = screen.getByPlaceholderText(field)
    const form = within(input.closest('form')!)
    const submit = form.getByText('Создать')
    expect(submit).toBeDisabled()
    await user.type(input, 'Новое')
    if (endpoint === '/tags') {
      expect(submit).toBeDisabled()
      await user.click(form.getByText('Выберите группу'))
      await user.click(form.getByText('Архив'))
    }
    if (endpoint === '/platforms') await user.selectOptions(form.getByRole('combobox'), 'TaskTracker')
    await user.click(submit)
    expect(await screen.findByText(/Уже существует/)).toBeVisible()
    expect(input).toHaveValue('Новое')
    app.routes[key] = result
    await user.click(form.getByText('Создать'))
    expect(await screen.findByText('Успех')).toBeVisible()
    await waitFor(() => expect(input).toHaveValue(''))
    expect(app.requests(key).map(r => r.body)).toEqual([create, create])
  })

  it.each([true, false])('редактирование с сохранением идентификатора, успех = %s', async ok => {
    const key = 'PUT ' + endpoint + '/' + id
    const { user, requests } = await visit(path, { ...routes, [key]: ok ? null : duplicate })
    const row = await actions(name)
    await user.click(row.edit)
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await user.click(row.edit)
    const modal = within(screen.getByRole('dialog'))
    const input = modal.getByDisplayValue(name)
    expect(modal.getByText('Подтвердить')).toBeDisabled()
    await user.clear(input)
    await user.type(input, 'Новое')
    if (endpoint === '/tags') {
      await user.click(modal.getByText('Языки'))
      await user.click(modal.getByText('Архив'))
    }
    if (endpoint === '/platforms') await user.selectOptions(modal.getByRole('combobox'), 'OtherPlatforms')
    await user.click(modal.getByText('Подтвердить'))
    expect(await screen.findByText(ok ? 'Успех' : /Уже существует/)).toBeVisible()
    expect(requests(key).map(r => r.body)).toEqual([edit])
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it.each([true, false])('удаление только после подтверждения, успех = %s', async ok => {
    const key = 'DELETE ' + endpoint + '/' + id
    const { user, requests } = await visit(path, { ...routes, [key]: ok ? null : failure(409) })
    const row = await actions(name)
    await user.click(row.remove)
    await user.click(screen.getByText('Нет'))
    expect(requests(key)).toHaveLength(0)
    await user.click(row.remove)
    await user.click(screen.getByText('Да'))
    expect(await screen.findByText(ok ? 'Успех' : /Ошибка сервера/)).toBeVisible()
    expect(requests(key)).toHaveLength(1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})

describe('Партнёры', () => {
  it('переходит между страницами, при поиске возвращается на первую', async () => {
    const { user, requests, router } = await visit('/settings/partners', {
      'GET /partners': ({ params }) => params.query
        ? { total: 0 }
        : { partners: [{ id: 'a', name: 'ТПУ ' + String(params.offset) }], total: 90 }
    })
    expect(await screen.findByText('ТПУ 0')).toBeVisible()
    expect(screen.getByLabelText('Предыдущая страница')).toBeDisabled()
    await user.click(screen.getByLabelText('Следующая страница'))
    await screen.findByText('ТПУ 10')
    await user.click(screen.getByLabelText('Страница 9'))
    await screen.findByText('ТПУ 80')
    expect(screen.getByLabelText('Следующая страница')).toBeDisabled()
    await user.click(screen.getByLabelText('Предыдущая страница'))
    await screen.findByText('ТПУ 70')
    await user.type(screen.getByPlaceholderText('Найти партнёра...'), 'ТЕСТ')
    expect(await screen.findByText('Ничего не нашлось')).toBeVisible()
    expect(requests('GET /partners').at(-1)?.params).toEqual({ offset: 0, limit: 10, query: 'тест' })
    expect(router.state.location.search).toContain('page=1')
  })

  it('проверяет формат фотографии и отправляет адрес партнёра', async () => {
    const { user, requests } = await visit('/settings/partners', {
      'GET /partners': { total: 0 }, 'POST /partners': { partnerId: 'new' }
    })
    await user.type(await screen.findByPlaceholderText('Имя партнёра'), 'Банк')
    const url = screen.getByPlaceholderText('URL на фото партнёра')
    await user.type(url, 'не ссылка')
    await user.tab()
    expect(screen.getByText('Некорректный формат URL')).toBeVisible()
    expect(screen.getByText('Создать')).toBeDisabled()
    await user.click(within(url.parentElement!).getByRole('button'))
    await user.type(url, 'https://example.org/a.png')
    await user.click(screen.getByText('Создать'))
    expect(await screen.findByText(/успешно добавлен/)).toBeVisible()
    expect(requests('POST /partners')).toMatchObject([{ body: { name: 'Банк', profilePicture: 'https://example.org/a.png' } }])
    expect(requests('GET /partners')).toHaveLength(2)
  })

  it('показывает сообщение сервера при отказе в создании', async () => {
    const { user } = await visit('/settings/partners', {
      'GET /partners': { total: 0 }, 'POST /partners': duplicate
    })
    await user.type(await screen.findByPlaceholderText('Имя партнёра'), 'КБ')
    await user.click(screen.getByText('Создать'))
    expect(await screen.findByText(/Уже существует/)).toBeVisible()
  })
})

describe('Чекпоинты', () => {
  const point = { title: 'Отчёт', deadline: '2028-02-29' }
  const group = {
    id: 'p1', name: 'Весна',
    checkpoints: [{ title: 'Защита', deadline: '2028-05-01' }, point]
  }
  const list = { total: 1, checkpoints: [group] }

  it('переключает месяцы через границу года, учитывает длину каждого месяца и закрывается снаружи', async () => {
    vi.setSystemTime(new Date(2027, 11, 25, 12))
    const { user, requests } = await visit('/settings/checkpoints', {
      'GET /projects/checkpoints': { total: 0, checkpoints: [] }
    })
    await user.click((await screen.findAllByText('Выберите дату'))[0])
    let month = screen.getByText('Декабрь 2027')
    const names = ['Январь', 'Февраль', 'Март', 'Апрель', 'Май', 'Июнь',
      'Июль', 'Август', 'Сентябрь', 'Октябрь', 'Ноябрь', 'Декабрь']
    for (const [index, title] of names.entries()) {
      await user.click(month.nextElementSibling!)
      month = screen.getByText(title + ' 2028')
      const last = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][index]
      expect(screen.getByText(String(last))).toBeVisible()
      expect(screen.queryByText(String(last + 1))).toBeNull()
    }
    await user.click(month.previousElementSibling!)
    expect(screen.getByText('Ноябрь 2028')).toBeVisible()
    await user.click(screen.getByPlaceholderText('Название набора'))
    expect(screen.queryByText('Ноябрь 2028')).toBeNull()
    expect(requests('POST /projects/checkpoints')).toHaveLength(0)
  })

  // A calendar day currently submits the enclosing form before confirmation.
  it.fails('сохраняет локальную дату високосного дня без пустой строки и повторяет запрос после ошибки', async () => {
    vi.setSystemTime(new Date(2028, 0, 20, 12))
    const key = 'POST /projects/checkpoints'
    const { user, requests, routes } = await visit('/settings/checkpoints', {
      'GET /projects/checkpoints': { total: 0, checkpoints: [] }, [key]: duplicate
    })
    const title = await screen.findByPlaceholderText('Название набора')
    await user.type(title, 'Весна')
    await user.type(screen.getByPlaceholderText('Название чекпоинта'), 'Отчёт')
    expect(screen.getByText('Создать')).toBeDisabled()
    await user.click(screen.getAllByText('Выберите дату')[0])
    await user.click(screen.getByText('Январь 2028').nextElementSibling!)
    expect(screen.getByText('Февраль 2028')).toBeVisible()
    expect(screen.queryByText('30')).not.toBeInTheDocument()
    await user.click(screen.getByText('29'))
    expect(screen.getByText('29.02.2028')).toBeVisible()
    expect(requests(key)).toHaveLength(0)
    await user.click(screen.getByText('Создать'))
    expect(await screen.findByText(/Уже существует/)).toBeVisible()
    expect(title).toHaveValue('Весна')
    routes[key] = { checkpointId: 'p1' }
    await user.click(screen.getByText('Создать'))
    await screen.findByText('Успех')
    expect(requests(key).map(r => r.body)).toEqual(Array(2).fill({ name: 'Весна', checkpoints: [point] }))
    expect(title).toHaveValue('')
    expect(screen.getAllByPlaceholderText('Название чекпоинта')).toHaveLength(1)
  })

  it.each([true, false])('сортирует карточку по датам, разрешает изменить состав набора, успех = %s', async ok => {
    const key = 'PUT /projects/checkpoints/p1'
    const { user, requests } = await visit('/settings/checkpoints', {
      'GET /projects/checkpoints': list, [key]: ok ? 1 : duplicate
    })
    const row = await actions('Весна')
    expect(screen.getAllByRole('listitem').map(item => item.textContent)).toEqual(['Отчёт29.02.2028', 'Защита01.05.2028'])
    await user.click(row.edit)
    const modal = within(screen.getByRole('dialog'))
    expect(modal.getByText('Применить')).toBeDisabled()
    const first = modal.getByDisplayValue('Защита')
    await user.click(within(first.parentElement!).getByRole('button', { name: '' }))
    await user.type(modal.getByDisplayValue('Отчёт'), ' №1')
    await user.click(modal.getByText('Применить'))
    expect(await screen.findByText(ok ? 'Успех' : /Уже существует/)).toBeVisible()
    expect(requests(key)).toMatchObject([{ body: { id: 'p1', checkpoints: [{ ...point, title: 'Отчёт №1' }] } }])
  })

  it.each([true, false])('запрашивает подтверждение на удаление набора, успех = %s', async ok => {
    const key = 'DELETE /projects/checkpoints/p1'
    const { user, requests } = await visit('/settings/checkpoints', {
      'GET /projects/checkpoints': list, [key]: ok ? 1 : failure(500)
    })
    await user.click((await actions('Весна')).remove)
    await user.click(screen.getByText('Да'))
    expect(await screen.findByText(ok ? /p1 удалён/ : /Ошибка сервера/)).toBeVisible()
    expect(requests(key)).toHaveLength(1)
  })
})
