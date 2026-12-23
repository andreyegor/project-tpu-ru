import { isAxiosError } from 'axios'
import type { AuthErrorInfo } from '@/entities/user'

export const INVALID_CALLBACK_ERROR: AuthErrorInfo = {
  title: 'Сессия входа устарела',
  description: 'Не удалось подтвердить параметры авторизации. Попробуйте войти ещё раз.',
}

interface AxiosLikeError {
  code?: string
  response?: { status?: number }
}

export function getAuthErrorMessage(error: unknown): AuthErrorInfo {
  const err = (typeof error === 'object' && error !== null ? error : {}) as AxiosLikeError
  const status = err.response?.status
  const code = err.code

  if (code === 'ECONNABORTED' || code === 'ETIMEDOUT' || status === 504) {
    return {
      title: 'Сервер авторизации не отвечает',
      description:
        'Запрос на вход превысил время ожидания. Сервис авторизации сейчас недоступен или перегружен — попробуйте повторить позже.',
    }
  }

  if (!err.response && (code === 'ERR_NETWORK' || isAxiosError(error))) {
    return {
      title: 'Нет соединения с сервером',
      description:
        'Не удалось связаться с сервером платформы. Проверьте подключение к интернету и попробуйте снова.',
    }
  }

  if (status !== undefined && status >= 500) {
    return {
      title: 'Ошибка на стороне сервера',
      description:
        'Сервер вернул ошибку при завершении входа. Попробуйте повторить через пару минут.',
    }
  }

  if (status === 400 || status === 401 || status === 403) {
    return {
      title: 'Не удалось завершить вход',
      description: 'Код авторизации устарел или недействителен. Попробуйте выполнить вход заново.',
    }
  }

  return {
    title: 'Не удалось выполнить вход',
    description: 'Произошла непредвиденная ошибка при авторизации. Попробуйте повторить попытку.',
  }
}
