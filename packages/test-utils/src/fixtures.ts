import type { components, UserCardDto } from '@tpu/api-client'

export const skill = { roleTypeId: 'dev', skillId: 'ts', skillName: 'TypeScript' }
export const roleType = { id: 'dev', name: 'Разработчик' }
export const tag = { tagId: 'web', tagName: 'Веб', groupId: 'tech' }
export const partner = { projectPartnerId: 'partner1', name: 'Лаборатория' }
export const points = {
  id: 'checkpoints-2028',
  checkpoints: [
    { title: 'Старт', deadline: '2028-01-01' },
    { title: 'Состав команды', deadline: '2028-02-01' },
    { title: 'Защита', deadline: '2028-05-01' }
  ]
}
export const role = {
  roleId: 'dev-role', roleType, placesCount: 3, minPlacesCount: 2, places: [2],
  skills: [skill], applicationsCount: 1, relevance: 0.8
} satisfies components['schemas']['ProjectRoleView']

export const project = {
  id: 'project1', ownerId: 1, status: 'Recruiting', partner,
  meta: { title: 'Карта кампуса', description: 'Навигация по корпусам' },
  checkpoints: points, roles: [role], primaryTag: tag,
  tags: [{ tagId: 'maps', tagName: 'Карты', groupId: 'tech' }],
  prdMeta: { projectGoal: 'Найти аудиторию', prerequisites: 'Знание JS', keyFunctionality: ['Поиск'] },
  isPromoted: false, isLikedByMe: false, hasPendingProposal: false
} satisfies components['schemas']['StudyProjectResponse']

export const studentCard = {
  userId: 2, email: 'student@example.org', roles: ['Student'],
  meta: { firstName: 'Иван', lastName: 'Петров' }
} satisfies UserCardDto

export const student = {
  ...studentCard,
  meta: {
    ...studentCard.meta, bio: 'Создаю карты', interests: 'География',
    skills: [{ roleTypeId: 'dev', roleTypeName: roleType.name, skills: [skill] }],
    messengers: { telegram: '@petrov', vk: 'ivan', element: '@user:example.org' },
    portfolioLink: 'https://example.org/cv'
  },
  roles: { Student: { course: '2', school: 'ИШИТР', meta: { group: '8К21' } } }
} satisfies components['schemas']['UserResponse']

export const admin = {
  userId: 1, email: 'admin@example.org', roles: { Admin: {} },
  meta: { firstName: 'Анна', lastName: 'Иванова', bio: '', messengers: {} }
} satisfies components['schemas']['UserResponse']
