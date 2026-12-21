// @vitest-environment jsdom
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { student } from '@tpu/test-utils'
import { createMemoryRouter, RouterProvider } from 'react-router-dom'
import { expect, it } from 'vitest'
import { getProjectFormatTranslation, ProjectModerationStatus, ProjectPublicStatusLabel, typeProjectsLabel } from '@/entities/project'
import { placeholderUser, UserRow } from '@/entities/user'
import { browser } from './app'

it.each([
  ['42', '/profile/42'],
  ['', '/profile']
])('строка участника с ID «%s» показывает компетенции и ведёт на %s', async (id, path) => {
  browser()
  const user = userEvent.setup({ delay: null })
  const member = {
    ...placeholderUser, id, profilePicture: '/user.svg',
    meta: {
      ...placeholderUser.meta, ...student.meta, name: 'Иван Петров',
      skills: [...student.meta.skills, { roleTypeId: 'qa', roleTypeName: 'Тестировщик', skills: [] }]
    }
  }
  const router = createMemoryRouter([
    { path: '/', element: <UserRow user={member} /> },
    { path: '/profile/:id?', element: <h1>Профиль</h1> }
  ])
  render(<RouterProvider router={router} />)
  expect(screen.getByAltText('Фото профиля')).toHaveAttribute('src', '/user.svg')
  expect(screen.getByText('Разработчик, Тестировщик')).toBeVisible()
  await user.click(screen.getByRole('heading', { name: 'Иван Петров' }))
  expect(await screen.findByText('Профиль')).toBeVisible()
  expect(router.state.location.pathname).toBe(path)
  router.dispose()
})

it('в карточке и текстовом описании названия всех форматов совпадают', () => {
  const view = render(null)
  for (const kind of ['Real', 'Study', 'Case'] as const) {
    view.rerender(typeProjectsLabel(kind))
    expect(screen.getByText(getProjectFormatTranslation(kind))).toBeVisible()
  }
})

it('показывает публичный статус проекта и соответствующий ему этап модерации', () => {
  const view = render(null)
  for (const [status, publicName, moderationName] of [
    ['Pending', 'На модерации', 'Ожидает модерации'],
    ['NeedsRework', 'Требует доработки', 'На доработке'],
    ['Rejected', 'Отклонён модератором', 'Отклонён'],
    ['Archived', 'В архиве', 'В архиве'],
    ['Recruiting', 'Набор на проект', 'Опубликован'],
    ['RecruitmentCompleted', 'Набор завершён', 'Опубликован'],
    ['InProgress', 'В работе', 'Опубликован'],
    ['Completed', 'Завершён', 'Опубликован'],
    ['NotImplemented', 'Не реализован', 'Опубликован']
  ] as const) {
    view.rerender(<ProjectPublicStatusLabel status={status} />)
    expect(screen.getByText(publicName)).toBeVisible()
    view.rerender(<ProjectModerationStatus status={status} />)
    expect(screen.getByText(moderationName)).toBeVisible()
  }
})
