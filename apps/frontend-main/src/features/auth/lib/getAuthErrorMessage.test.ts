import { describe, expect, it } from 'vitest'
import { AxiosError } from 'axios'
import { getAuthErrorMessage } from './getAuthErrorMessage'

describe('getAuthErrorMessage', () => {
  it('returns timeout message for ECONNABORTED', () => {
    const result = getAuthErrorMessage({ code: 'ECONNABORTED' })
    expect(result.title).toBe('Сервер авторизации не отвечает')
  })

  it('returns timeout message for HTTP 504', () => {
    const result = getAuthErrorMessage({ response: { status: 504 } })
    expect(result.title).toBe('Сервер авторизации не отвечает')
  })

  it('returns network message for ERR_NETWORK or AxiosError without response', () => {
    expect(getAuthErrorMessage({ code: 'ERR_NETWORK' }).title).toBe('Нет соединения с сервером')
    expect(getAuthErrorMessage(new AxiosError('Network Error')).title).toBe(
      'Нет соединения с сервером'
    )
  })

  it('returns server error message for HTTP 500', () => {
    const result = getAuthErrorMessage({ response: { status: 500 } })
    expect(result.title).toBe('Ошибка на стороне сервера')
  })

  it('returns invalid auth code message for HTTP 401', () => {
    const result = getAuthErrorMessage({ response: { status: 401 } })
    expect(result.title).toBe('Не удалось завершить вход')
  })

  it('returns generic fallback for unknown errors', () => {
    const result = getAuthErrorMessage(new Error('unexpected'))
    expect(result.title).toBe('Не удалось выполнить вход')
  })
})
