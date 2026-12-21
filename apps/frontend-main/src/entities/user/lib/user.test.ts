import { describe, expect, it } from 'vitest'
import { getAvatarRoleInfo } from './getAvatarRoleInfo'
import { mapUserBaseDto, mapUserDto } from './mappers'
import { canCreateProjects, getHighestRole, getSwitchableRoles, isManagerRole } from './roles'
import type { UserCard, UserDto, UserRole } from '../model/types'

const card: UserCard = {
  userId: 7,
  email: 'member@example.com',
  meta: { firstName: 'Анна', lastName: 'Иванова', patronym: 'Олеговна' },
}

const studentRole = { type: 'Student', weight: 2, course: '3', school: 'ИШИТР', meta: { group: '6Б31' } } as const

describe('user payload mapping', () => {
  it('reads course, group and competencies from a full student profile', () => {
    const dto: UserDto = {
      ...card,
      meta: {
        ...card.meta,
        bio: 'Frontend developer',
        interests: '',
        skills: [{ roleTypeId: 'developer', roleTypeName: 'Разработчик', skills: [] }],
        experience: '',
        messengers: {},
        portfolioLink: '',
      },
      roles: { Student: studentRole, Curator: {} },
    }

    const user = mapUserDto(dto)
    expect(user).toMatchObject({
      id: '7',
      group: '6Б31',
      grade: 3,
      meta: { name: 'Анна Иванова Олеговна' },
      competencies: ['Разработчик'],
    })
    expect(user.roles).toEqual([studentRole, { type: 'Curator', weight: 3 }])
    expect(mapUserBaseDto(dto)).toMatchObject({ grade: 3, group: '6Б31' })
  })

  it('preserves concise cards and treats an invalid course as missing', () => {
    expect(mapUserBaseDto({
      ...card,
      meta: { firstName: '', lastName: '' },
      roles: ['Moderator'],
      grade: 'unknown',
    })).toMatchObject({
      id: '7',
      grade: undefined,
      roles: [{ type: 'Moderator', weight: 4 }],
      meta: { name: 'member@example.com' },
    })
  })

  it('defaults meta.messengers to an empty object when missing', () => {
    const dto = {
      ...card,
      meta: {
        ...card.meta,
        interests: '',
        skills: [],
        portfolioLink: '',
      },
      roles: { Student: studentRole },
    } as unknown as UserDto

    expect(mapUserDto(dto).meta.messengers).toEqual({})
  })
})

describe('user roles', () => {
  const roles: UserRole[] = [{ type: 'Admin', weight: 6 }, { type: 'Curator', weight: 3 }, studentRole]

  it('selects the highest role, falling back to the default user', () => {
    expect(getHighestRole(roles).type).toBe('Admin')
    expect(getHighestRole([]).type).toBe('Default')
  })

  it('orders switchable roles by weight, collapses Mentor into Curator, and leaves input intact', () => {
    expect(getSwitchableRoles(roles).map(role => role.type)).toEqual(['Student', 'Curator'])
    expect(getSwitchableRoles([...roles, { type: 'Mentor', weight: 3 }]).map(role => role.type)).toEqual(['Student', 'Curator'])
    expect(getSwitchableRoles([{ type: 'Mentor', weight: 3 }, studentRole]).map(role => role.type)).toEqual(['Student', 'Curator'])
    expect(roles.map(role => role.type)).toEqual(['Admin', 'Curator', 'Student'])
  })

  it('recognizes manager roles and project creation capability', () => {
    expect(isManagerRole('Curator')).toBe(true)
    expect(isManagerRole('Student')).toBe(false)
    expect(canCreateProjects({ capabilities: ['CanCreateProjects'] })).toBe(true)
    expect(canCreateProjects({ capabilities: [] })).toBe(false)
    expect(canCreateProjects(null)).toBe(false)
  })

  it('prioritizes avatar badges across compact and full user payloads', () => {
    expect(getAvatarRoleInfo(['Mentor', { type: 'Moderator' }, 'Admin'])?.fallback).toBe('admin')
    expect(getAvatarRoleInfo([{ type: 'Moderator' }, 'Mentor'])?.fallback).toBe('moder')
    expect(getAvatarRoleInfo(['Mentor'])?.fallback).toBe('mentor')
    expect(getAvatarRoleInfo(['Student'])).toBeUndefined()
  })
})
