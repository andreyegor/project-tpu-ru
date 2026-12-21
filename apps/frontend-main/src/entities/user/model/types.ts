/* eslint-disable @typescript-eslint/no-empty-object-type */
import type { UserCardDto, UserMessengers } from '@tpu/api-client'

export type SkillDto = {
  skillId: string
  skillName: string
}

export type CompetenceDto = {
  roleTypeId: string
  roleTypeName: string
  skills: SkillDto[]
} // TODO убрать экспорт

export type User = UserBase & {
  profilePicture: string
  group?: string
  meta: {
    firstName: string
    lastName: string
    patronym?: string
    bio: string
    interests: string
    skills: CompetenceDto[]
    experience: string
    messengers: Messengers
    portfolioLink: string
  }
  capabilities: string[]
}

export type Messengers = UserMessengers

export type MessengerType = keyof Messengers

export type UserBase = {
  id: string
  email: string
  roles: UserRole[]
  profilePicture: string
  competencies?: string[]
  grade?: number
  group?: string
  meta: {
    name: string
    firstName?: string
    lastName?: string
    patronym?: string
  }
}

export type UserCard = UserCardDto & {
  grade?: string
  group?: string
  meta: {
    patronym?: string
  }
}

export type { UserCardDto }
export type UserBaseDto = UserCard

export type UserDto = {
  userId: number
  email: string
  profilePicture?: string
  capabilities?: string[]
  meta: {
    firstName: string
    lastName: string
    patronym?: string
    bio: string
    interests: string
    skills: CompetenceDto[]
    experience: string
    messengers: Messengers
    portfolioLink: string
  }
  group?: string
  grade?: string
  roles: {
    Default?: {}
    Student?: {
      course: string
      school: string
      meta: {
        group: string
      }
    }
    Admin?: {}
    Curator?: {}
    Mentor?: {}
    Moderator?: {}
    ROOP?: {}
    Teacher?: {}
  }
}

type Role<T> = {
  [K in keyof Required<T>]: { type: K, weight: number } & T[K]
}[keyof Required<T>]

export type UserRole = Role<UserDto['roles']>
export type UserSwitchableRole = Extract<UserRole, { type: 'Student' | 'Curator' | 'Moderator' }>

export type { StudentScoreResponse } from '@tpu/api-client'
