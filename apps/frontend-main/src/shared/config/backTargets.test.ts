import { describe, expect, it } from 'vitest'
import { backLabel } from './backTargets'
import { buildRoute, ROUTES } from './routes'

describe('backLabel', () => {
  it.each([
    [ROUTES.MAIN, 'Моя платформа'],
    [ROUTES.PROJECTS.CREATE, 'Создание проекта'],
    [ROUTES.PROJECTS.RECRUITMENT, 'Проекты в наборе'],
    [buildRoute.project('42'), 'Проект'],
    [ROUTES.PROFILE.BASE, 'Мой профиль'],
    [buildRoute.profileById('42'), 'Профиль'],
    [ROUTES.NOTIFICATION.BASE, 'Уведомления']
  ])('returns the label for %s', (url, label) => {
    expect(backLabel(url)).toBe(label)
  })

  it.each([
    [ROUTES.ACTIVITY.MY_PROJECTS, 'Мои проекты'],
    [ROUTES.ACTIVITY.MY_APPLICATIONS, 'Мои отклики'],
    [ROUTES.MANAGE.TEAMS, 'Отклики и команда'],
    [ROUTES.MODERATION.COMPLAINTS, 'Входящие жалобы']
  ])('matches the fragment for %s', (url, label) => {
    expect(backLabel(url)).toBe(label)
  })

  it.each([
    ROUTES.LOGIN,
    ROUTES.ACTIVITY.BASE,
    ROUTES.MANAGE.BASE,
    ROUTES.MODERATION.BASE,
    '/nonexistent',
    '/projects/42/edit',
    '/activity#not-a-tab',
    `${ROUTES.MANAGE.GRADES}#extra`
  ])('skips %s as a return target', (url) => {
    expect(backLabel(url)).toBeNull()
  })
})
