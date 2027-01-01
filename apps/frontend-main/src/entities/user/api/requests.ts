import { createUserClient } from '@tpu/api-client'
import type { GetUsersRequest, UpdateProfileMetaRequest } from './types'
import type { StudentScoreResponse, User, UserDto } from '../model/types'
import { mapUserDto } from '../lib/mappers'
import { api } from '@/shared/api'
import { ENDPOINTS } from '@/shared/config'

const LOGIN_TIMEOUT_MS = 15_000

const userClient = createUserClient(api, ENDPOINTS, { loginTimeoutMs: LOGIN_TIMEOUT_MS })
export const { login, logout, getAuthStatus } = userClient

export async function getMe(): Promise<User> {
  const { data } = await api.get<UserDto>(ENDPOINTS.ME)
  return mapUserDto(data)
}

export async function getMyScores(): Promise<StudentScoreResponse> {
  const { data } = await api.get<StudentScoreResponse>(ENDPOINTS.SCORES_ME)
  return data
}

// TODO Undefined
export async function getUserById(uid: number): Promise<User> {
  const { data } = await api.get<UserDto>(`/users/${uid}`)
  return mapUserDto(data)
}

// Для выбора заказчика достаточно карточек из поиска. Полные профили не загружаем.
export async function searchUserNames(query: string, offset: number) {
  const { users = [], total } = await userClient.getUsers({ query, limit: 20, offset })
  const names = users.map(({ userId, meta }) => ({
    userId,
    name: [meta.firstName, meta.lastName].filter(Boolean).join(' ').trim() || 'Без имени'
  }))
  const next = offset + names.length
  return { names, nextOffset: names.length && next < total ? next : undefined }
}

export async function getUsers(params?: GetUsersRequest): Promise<{ users: User[]; total: number }> {
  const data = await userClient.getUsers({
    query: params?.query,
    limit: params?.limit ?? 20,
    offset: params?.offset ?? 0
  })

  const rawUsers = data?.users ?? []
  const total = data?.total ?? rawUsers.length

  // N+1-обогащение: один удалённый между листингом и enrich'ем пользователь
  // не должен ронять весь поиск — раньше Promise.all превращал 19 найденных
  // людей в «Пользователей с таким именем не найдено».
  const enrichedUsers = await Promise.allSettled(
    rawUsers.map((u) => getUserById(u.userId))
  )

  return {
    users: enrichedUsers.flatMap((r) => (r.status === 'fulfilled' ? [r.value] : [])),
    total
  }
}

export async function updateProfileMeta(payload: UpdateProfileMetaRequest): Promise<void> {
  await api.patch(ENDPOINTS.ME, payload)
}
