// @vitest-environment jsdom
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { failure, roleType, skill, student } from '@tpu/test-utils'
import { expect, it, vi } from 'vitest'
import { catalog, emptyProjects, home, mentor, study, visit } from './app'

const qa = { id: 'qa', name: 'Тестировщик' }
const profile = {
  'GET /skills': [skill, { skillId: 'auto', skillName: 'Автотесты', roleTypeId: 'qa' }],
  'GET /role-types': [roleType, qa], 'PATCH /users/me': null
}

async function editor(title: string) {
  const section = (await screen.findByText(title)).closest('section')!
  return within(section)
}

it.each([
  { label: 'Обо мне', field: 'bio' },
  { label: 'Мои интересы', field: 'interests' }
] as const)('проверяет длину «$label», откатывает черновик и сохраняет только изменённое поле', async ({ label, field }) => {
  const { user, requests, routes } = await visit('/profile', profile)
  const section = await editor(label)
  const input = section.getByRole('textbox')
  const edit = section.getByText('Редактировать')
  await user.click(edit)
  fireEvent.change(input, { target: { value: 'Слишком короткий текст' } })
  await user.click(section.getByText('Сохранить изменения'))
  expect(section.getByText('Мин: 100 символов')).toBeVisible()
  expect(requests('PATCH /users/me')).toHaveLength(0)
  await user.click(section.getByText('Отмена'))
  await user.click(within(screen.getByRole('dialog')).getByText('Удалить'))
  expect(input).toHaveValue(student.meta[field])
  await user.click(section.getByText('Редактировать'))
  const value = 'Изучаю разработку интерфейсов. '.repeat(4)
  fireEvent.change(input, { target: { value } })
  routes['GET /users/me'] = { ...student, meta: { ...student.meta, [field]: value } }
  await user.click(section.getByText('Отмена'))
  await user.click(within(screen.getByRole('dialog')).getByText('Сохранить'))
  await waitFor(() => expect(requests('GET /users/me')).toHaveLength(2))
  expect(requests('PATCH /users/me').map(r => r.body)).toEqual([{ [field]: value }])
  expect(input).toHaveValue(value)
})

it('предупреждает о несохранённом тексте при переходе и позволяет продолжить редактирование', async () => {
  const { user, router } = await visit('/profile', { ...profile, ...home })
  const section = await editor('Обо мне')
  await user.click(section.getByText('Редактировать'))
  fireEvent.change(section.getByRole('textbox'), { target: { value: 'Черновик' } })
  await user.click(screen.getByText('Главная'))
  await user.click(await screen.findByText('Вернуться к редактированию'))
  expect(router.state.location.pathname).toBe('/profile')
  expect(section.getByRole('textbox')).toHaveValue('Черновик')
  await user.click(screen.getByText('Главная'))
  await user.click(await screen.findByText('Покинуть страницу'))
  expect(await screen.findByText('С возвращением, Иван!')).toBeVisible()
})

it('нормализует ссылку портфолио, сообщает об ошибках и удаляет через null', async () => {
  const { user, routes, requests } = await visit('/profile', { ...profile, 'PATCH /users/me': failure(422) })
  const input = await screen.findByLabelText('Ссылка на портфолио')
  const change = (value: string) => fireEvent.change(input, { target: { value } })
  change('не ссылка')
  await user.click(screen.getByText('Сохранить'))
  expect(screen.getByText('Прикрепите действующую ссылку')).toBeVisible()
  await user.click(screen.getByText('Отмена'))
  expect(input).toHaveValue(student.meta.portfolioLink)
  change('example.org/new')
  await user.click(screen.getByText('Сохранить'))
  expect(await screen.findByText(/Не удалось сохранить изменения/)).toBeVisible()
  routes['PATCH /users/me'] = null
  await user.click(screen.getByText('Сохранить'))
  expect(await screen.findByDisplayValue('https://example.org/new')).toBeEnabled()
  routes['PATCH /users/me'] = failure(500)
  await user.click(screen.getByText('Удалить ссылку'))
  expect(await screen.findByText(/Прежняя ссылка сохранена/)).toBeVisible()
  routes['PATCH /users/me'] = null
  change('')
  await user.click(screen.getByText('Сохранить'))
  await waitFor(() => expect(input).toBeEnabled())
  expect(requests('PATCH /users/me').map(r => r.body)).toEqual([
    { portfolioLink: 'https://example.org/new' }, { portfolioLink: 'https://example.org/new' },
    { portfolioLink: null }, { portfolioLink: null }
  ])
})

it('фильтрует недопустимые символы в контакте, повторяет сохранение и удаление', async () => {
  const { user, routes, requests } = await visit('/profile', { ...profile, 'PATCH /users/me': failure(503) })
  const telegram = await screen.findByTitle('@petrov')
  const edit = telegram.closest('div:has(button)')!.querySelector('button')!
  await user.click(edit)
  const input = await screen.findByPlaceholderText('@id')
  fireEvent.change(input, { target: { value: 'пример' } })
  expect(input).toHaveValue('@petrov')
  fireEvent.change(input, { target: { value: 'x'.repeat(34) } })
  expect(input).toHaveValue('@petrov')
  await user.clear(input)
  await user.type(input, 'ivan_dev')
  expect(input).toHaveValue('@ivan_dev')
  await user.click(screen.getByText('Сохранить изменения'))
  expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось сохранить контакт')
  routes['PATCH /users/me'] = null
  await user.click(screen.getByText('Сохранить изменения'))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(requests('PATCH /users/me').at(-1)?.body).toEqual({ messengers: { telegram: '@ivan_dev' } })
  await user.click(edit)
  routes['PATCH /users/me'] = failure(503)
  await user.click(screen.getByText('Удалить'))
  expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось удалить контакт')
  routes['PATCH /users/me'] = null
  await user.click(screen.getByText('Удалить'))
  expect(requests('PATCH /users/me').at(-1)?.body).toEqual({ messengers: { telegram: null } })
})

it('предлагает редактировать фото в Личном кабинете ТПУ', async () => {
  const open = vi.spyOn(window, 'open').mockReturnValue(null)
  const { user } = await visit('/profile', profile)
  const info = (await screen.findByText('Петров')).closest('section')!
  await user.click(within(info).getByRole('button'))
  await user.click(await screen.findByText('Перейти в Личный кабинет'))
  expect(open).toHaveBeenCalledWith('https://lk.tpu.ru/profile/avatar_editor', '_blank', 'noreferrer')
  await user.click(screen.getByText('Отмена'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('добавляет компетенцию, требует подходящий навык и передаёт идентификаторы', async () => {
  const { user, requests } = await visit('/profile', profile)
  const title = await screen.findByText('Мои навыки')
  await user.click(within(title.parentElement!).getByText('Редактировать'))
  await user.click(screen.getByText('Добавить компетенцию'))
  const modal = within(await screen.findByRole('dialog'))
  await user.click(await modal.findByText('Тестировщик'))
  await user.click(modal.getByText('Выбрать и продолжить'))
  await user.click(screen.getByText('Сохранить изменения'))
  expect(await screen.findByText(/Выберите хотя бы по 1 навыку/)).toHaveTextContent('Тестировщик')
  expect(requests('PATCH /users/me')).toHaveLength(0)
  await user.click(screen.getByText('Добавить навыки'))
  await user.click(await screen.findByText('Автотесты'))
  await user.click(screen.getByText('свернуть'))
  await user.click(screen.getByText('Сохранить изменения'))
  await waitFor(() => expect(requests('PATCH /users/me').map(r => r.body)).toEqual([{
    skills: [{ roleTypeId: 'dev', skillIds: ['ts'] }, { roleTypeId: 'qa', skillIds: ['auto'] }]
  }]))
})

it('открывает свой опубликованный вид и не показывает элементы редактирования', async () => {
  const { user, requests } = await visit('/profile', {
    ...profile, 'GET /users/2': student, 'GET /me/projects/participating': emptyProjects, 'GET /projects': emptyProjects
  })
  await user.click(await screen.findByText('Посмотреть опубликованный вид'))
  expect(await screen.findByText('Создаю карты')).toBeVisible()
  expect(screen.getByLabelText('Ссылка на портфолио')).toBeDisabled()
  expect(screen.queryByText('Редактировать')).not.toBeInTheDocument()
  expect(requests('GET /me/projects/participating')).toHaveLength(1)
})

it('в чужом профиле оставляет только реальные участия и даёт найти контакты на телефоне', async () => {
  const { user, requests } = await visit('/profile/1', {
    ...profile, 'GET /users/1': mentor,
    'GET /projects': { hits: [study, { ...study, id: 'past', status: 'NotImplemented' }], total: 2 }
  }, 390)
  expect(await screen.findByText('Орлова')).toBeVisible()
  expect(requests('GET /projects')[0].params).toMatchObject({ userId: 1 })
  expect(screen.queryByText(study.meta.title)).not.toBeInTheDocument()
  await user.click(screen.getByText('Связаться'))
  expect(screen.getByText('Контакты')).toBeVisible()
})

it('при неполном профиле даёт заполнить его сразу', async () => {
  const { user, router } = await visit('/projects/recruitment', {
    ...profile, ...catalog, 'GET /users/me': { ...student, meta: { ...student.meta, bio: '' } }
  })
  await user.click(await screen.findByText('Перейти к заполнению'))
  expect(await screen.findByText('Обо мне')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/profile')
})

it.each([
  { url: '/profile/4', key: 'GET /users/4', text: 'Пользователь не найден' },
  { url: '/profile', key: 'GET /users/me', text: 'Не удалось загрузить данные профиля' }
])('отображает отказ при загрузке $url', async ({ url, key, text }) => {
  await visit(url, { ...profile, 'GET /projects': emptyProjects, [key]: failure(404) })
  expect(await screen.findByText(text)).toBeVisible()
})

it('закрывает неизменённые навыки сразу и восстанавливает удалённый навык при отказе от сохранения', async () => {
  const { user, requests } = await visit('/profile', profile)
  const title = await screen.findByText('Мои навыки')
  const edit = () => user.click(within(title.parentElement!).getByText('Редактировать'))
  await edit()
  await user.click(screen.getByText('Отмена'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  await edit()
  await user.click(within(screen.getByText('TypeScript')).getByRole('button'))
  expect(screen.queryByText('TypeScript')).not.toBeInTheDocument()
  await user.click(screen.getByText('Отмена'))
  await user.click(within(screen.getByRole('dialog')).getByText('Удалить'))
  expect(screen.getByText('TypeScript')).toBeVisible()
  expect(requests('PATCH /users/me')).toHaveLength(0)
})

it('для первой компетенции позволяет повторить загрузку навыков и сохранить выбор из диалога', async () => {
  const { user, requests, routes } = await visit('/profile', {
    ...profile,
    'GET /users/me': { ...student, meta: { ...student.meta, skills: [] } },
    'GET /skills': failure(503)
  })
  await user.click(await screen.findByText('Добавить компетенцию'))
  const modal = within(await screen.findByRole('dialog'))
  await user.click(await modal.findByText('Разработчик'))
  await user.click(modal.getByText('Выбрать и продолжить'))
  await user.click(screen.getByText('Добавить навыки'))
  expect(await screen.findByText('Не удалось загрузить навыки')).toBeVisible()
  routes['GET /skills'] = [skill]
  await user.click(screen.getByText('Повторить'))
  await user.click(await screen.findByText('TypeScript'))
  await user.click(screen.getByText('свернуть'))
  await user.click(screen.getByText('Отмена'))
  routes['GET /users/me'] = student
  await user.click(within(screen.getByRole('dialog')).getByText('Сохранить'))
  await waitFor(() => expect(requests('PATCH /users/me').map(r => r.body)).toEqual([{
    skills: [{ roleTypeId: 'dev', skillIds: ['ts'] }]
  }]))
  expect(await screen.findByText('TypeScript')).toBeVisible()
})
