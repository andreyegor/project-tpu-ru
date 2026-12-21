// @vitest-environment jsdom
import { screen, waitFor, within } from '@testing-library/react'
import { failure, project, student, studentCard } from '@tpu/test-utils'
import { expect, it } from 'vitest'
import { visit } from './app'

const userRoutes = {
  'GET /users/2': student,
  'GET /users/2/scores': { userId: 2, totalScore: 48 },
  'GET /projects': { hits: [], total: 0 }
}

it('показывает старшую роль, открывает профиль, контакты, данные студента и баллы', async () => {
  const { user, router } = await visit('/users', {
    ...userRoutes,
    'GET /users': { users: [
      { ...studentCard, roles: ['Student', 'Admin', 'Teacher'] },
      { ...studentCard, userId: 4, roles: undefined }
    ], total: 2 }
  })
  expect(await screen.findByText('Пользователь')).toBeVisible()
  await user.click(screen.getByText('Админ'))
  expect(await screen.findByText('8К21')).toBeVisible()
  expect(router.state.location.pathname).toBe('/user/2')
  expect(screen.getByText('48')).toBeVisible()
  expect(screen.getByText('@petrov')).toHaveAttribute('href', 'https://t.me/petrov')
  expect(screen.getByText('ivan')).toHaveAttribute('href', 'https://vk.com/ivan')
  expect(screen.getByText('@user:example.org').closest('a')).toBeNull()
  expect(screen.getByText(student.email)).toHaveAttribute('href', 'mailto:' + student.email)
  expect(screen.getByText('TypeScript')).toBeVisible()
  expect(screen.getByText('Проектов пока нет')).toBeVisible()
})

it('проверяет обязательные поля роли студента и отображает данные из обновлённого кеша', async () => {
  const { user, requests } = await visit('/user/2', {
    ...userRoutes, 'GET /users/2': { ...studentCard, roles: {} }, 'PUT /users/2/roles/Student': null
  })
  const toggle = await screen.findByRole('button', { name: 'Студент' })
  await user.click(toggle)
  await user.click(screen.getByText('Назначить'))
  expect(screen.getByText('Заполните курс, школу и группу')).toBeVisible()
  expect(requests('PUT /users/2/roles/Student')).toHaveLength(0)
  await user.click(screen.getByText('Отмена'))
  await user.click(toggle)
  await user.type(screen.getByPlaceholderText('Курс'), ' 2 ')
  await user.type(screen.getByPlaceholderText('Инженерная школа'), 'ИШИТР')
  await user.type(screen.getByPlaceholderText('Группа'), '8К21 ')
  await user.click(screen.getByText('Назначить'))
  expect(await screen.findByText('8К21')).toBeVisible()
  expect(requests('PUT /users/2/roles/Student')).toMatchObject([{ body: student.roles.Student }])
  expect(toggle).toHaveAttribute('aria-pressed', 'true')
})

it.each([true, false])('выдаёт и отзывает роль после подтверждения, успех = %s', async ok => {
  const { user, requests } = await visit('/user/2', {
    ...userRoutes, 'PUT /users/2/roles/Mentor': ok ? null : failure(403),
    'DELETE /users/2/roles/Student': ok ? null : failure(409)
  })
  const mentor = await screen.findByRole('button', { name: 'Ментор' })
  await user.click(mentor)
  expect(screen.getByText('Назначить роль «Ментор»?')).toBeVisible()
  await user.click(screen.getByText('Нет'))
  expect(requests('PUT /users/2/roles/Mentor')).toHaveLength(0)
  await user.click(mentor)
  await user.click(screen.getByText('Да'))
  await screen.findByText(ok ? /добавлена/ : /При добавлении роли/)
  expect(mentor).toHaveAttribute('aria-pressed', String(ok))
  const enrolled = screen.getByRole('button', { name: 'Студент' })
  await user.click(enrolled)
  expect(screen.getByText('Снять роль «Студент»?')).toBeVisible()
  await user.click(screen.getByText('Да'))
  await screen.findByText(ok ? /удалена/ : /При удалении роли/)
  expect(enrolled).toHaveAttribute('aria-pressed', String(!ok))
})

it('быстрое назначение исключает дубликаты и не отправляет снятых с выбора пользователей', async () => {
  const { user, requests } = await visit('/users', {
    'GET /users': { users: [studentCard, { ...studentCard, userId: 3 }], total: 2 },
    'PUT /users/3/roles/Mentor': null
  })
  const submit = await screen.findByText('Подтвердить')
  expect(submit).toBeDisabled()
  await user.type(screen.getByPlaceholderText('Имя или ID пользователя'), 'Петр')
  await user.click(await screen.findByText('Петров Иван [2]'))
  await user.click(screen.getByText('Петров Иван [3]'))
  await user.click(screen.getAllByLabelText('Убрать')[0])
  await user.click(submit)
  expect(await screen.findByText(/ID 3 добавлена/)).toBeVisible()
  expect(requests('PUT /users/3/roles/Mentor')).toHaveLength(1)
  expect(screen.getByText('Выберите пользователей в поиске выше')).toBeVisible()
})

it('объединяет участие с руководством, исключает чужие проекты и фильтрует результат', async () => {
  const owned = { ...project, id: 'own', ownerId: 2, meta: { title: 'Робот', description: '' } }
  const { user, requests } = await visit('/user/2', {
    ...userRoutes,
    'GET /projects': ({ params }) => ({
      hits: params.managerId ? [project, owned, { ...project, id: 'foreign' }] : [project], total: 3
    })
  })
  expect(await screen.findByTitle('Робот')).toBeVisible()
  expect(screen.getAllByTitle(project.meta.title)).toHaveLength(1)
  expect(screen.queryByTitle('foreign')).not.toBeInTheDocument()
  await user.type(screen.getByPlaceholderText('Найти проект...'), 'КАРТА')
  await waitFor(() => expect(screen.queryByTitle('Робот')).not.toBeInTheDocument())
  expect(await screen.findByTitle(project.meta.title)).toBeVisible()
  expect(requests('GET /projects').map(r => r.params)).toEqual(expect.arrayContaining([
    expect.objectContaining({ userId: 2, q: 'карта' }),
    expect.objectContaining({ managerId: 2, q: 'карта' })
  ]))
})

it.each([
  { status: 200, text: 'Пользователи не найдены' },
  { status: 500, text: 'Не удалось загрузить пользователей' }
])('обрабатывает ответ списка пользователей $status', async ({ status, text }) => {
  await visit('/users', { 'GET /users': status === 200 ? { total: 0 } : failure(status) })
  expect(await screen.findByText(text)).toBeVisible()
})

it('не даёт менять роли, если профиль недоступен', async () => {
  await visit('/user/2', {
    'GET /users/2': failure(404), 'GET /users/2/scores': failure(404), 'GET /projects': failure(500)
  })
  expect(await screen.findByText('Не удалось загрузить проекты')).toBeVisible()
  expect(screen.getByText('Ошибка')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Админ' })).not.toBeInTheDocument()
})

it('при поиске с другой страницы возвращает первый результат, а при очистке восстанавливает список', async () => {
  const { user, router, requests } = await visit('/users', {
    'GET /users': ({ params }) => params.query
      ? { users: [], total: 0 }
      : { users: [{ ...studentCard, email: params.offset ? 'next@example.org' : studentCard.email }], total: 21 }
  })
  await user.click(await screen.findByRole('button', { name: 'Следующая страница' }))
  expect(await screen.findByText('next@example.org')).toBeVisible()
  expect(requests('GET /users').at(-1)?.params).toMatchObject({ offset: 20, limit: 20 })
  const input = screen.getByPlaceholderText('Найти пользователя...')
  await user.type(input, 'АБВ')
  expect(await screen.findByText('Пользователи не найдены', {}, { timeout: 2500 })).toBeVisible()
  expect(requests('GET /users').at(-1)?.params).toMatchObject({ query: 'абв', offset: 0 })
  expect(new URLSearchParams(router.state.location.search).get('page')).toBe('1')
  await user.click(within(input.parentElement!).getByRole('button'))
  expect(await screen.findByText(studentCard.email, {}, { timeout: 2500 })).toBeVisible()
  expect(new URLSearchParams(router.state.location.search).has('query')).toBe(false)
  expect(input).toHaveValue('')
})
