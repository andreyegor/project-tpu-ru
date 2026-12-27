import axios from 'axios'
import type { BackendError } from './types'

/** Extracts a non-empty user-facing error message from Axios/network/unknown errors. */
export function getErrorMessage(error: unknown, fallback = 'Неизвестная ошибка'): string {
  if (axios.isAxiosError<BackendError | string>(error)) {
    const data = error.response?.data
    if (data && typeof data === 'object' && typeof data.msg === 'string' && data.msg.trim()) {
      return data.msg.trim()
    }
    if (typeof data === 'string' && data.trim()) {
      return data.trim()
    }
    if (error.response?.status) {
      return `Ошибка запроса (${error.response.status})`
    }
    if (error.message?.trim()) {
      return error.message.trim()
    }
    return fallback
  }

  if (error instanceof Error && error.message.trim()) {
    return error.message.trim()
  }

  return fallback
}
