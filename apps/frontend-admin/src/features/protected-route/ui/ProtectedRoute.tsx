import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Navigate, Outlet } from 'react-router-dom'
import styles from './ProtectedRoute.module.css'
import {
  canAccessAdminPanel,
  hasAnyCapability,
  logout,
  useAuthStore,
  useMe,
  type UserCapability
} from '@/entities/user'
import { Card, LoadingState, ROUTES, assertNever } from '@/shared'

const LOGOUT_SYNC_KEY = 'auth:logout_ts'

export const ProtectedRoute = () => {
  const status = useAuthStore(state => state.status)
  const setStatus = useAuthStore(state => state.setStatus)
  const setLoggedOut = useAuthStore(state => state.setLoggedOut)
  const queryClient = useQueryClient()
  const [isLoggingOut, setIsLoggingOut] = useState(false)
  const prevUserIdRef = useRef<string | null>(null)

  const me = useMe(status === 'authenticated')

  useEffect(() => {
    const currentId = me.data?.id ?? null
    if (prevUserIdRef.current && currentId && prevUserIdRef.current !== currentId) {
      queryClient.removeQueries({
        predicate: query => !(query.queryKey[0] === 'user' && query.queryKey[1] === 'me')
      })
    }
    if (currentId) {
      prevUserIdRef.current = currentId
    }
  }, [me.data?.id, queryClient])

  const handleSignOut = async () => {
    setIsLoggingOut(true)
    try {
      await logout()
    } catch {
      // Clear local session state even if logout request fails
    } finally {
      queryClient.clear()
      setLoggedOut(true)
      setStatus('unauthenticated')
      try {
        localStorage.setItem(LOGOUT_SYNC_KEY, String(Date.now()))
      } catch {
        // Ignore storage restrictions
      }
      setIsLoggingOut(false)
    }
  }

  switch (status) {
    case 'idle':
    case 'loading':
      return <LoadingState variant='fullscreen' label='Проверяем авторизацию...' />
    case 'unauthenticated':
      return <Navigate to={ROUTES.LOGIN} replace />
    case 'authenticated': {
      if (me.isLoading) {
        return <LoadingState variant='fullscreen' label='Проверяем права доступа...' />
      }

      if (me.isError || !me.data) {
        return (
          <div className={styles.gate}>
            <Card title='Ошибка проверки доступа' className={styles.card}>
              <p className={styles.text}>Не удалось загрузить профиль пользователя. Повторите попытку или войдите снова.</p>
              <div className={styles.actions}>
                <button
                  type='button'
                  className={styles.primaryBtn}
                  onClick={() => {
                    void me.refetch()
                  }}
                >
                  Повторить
                </button>
                <button
                  type='button'
                  className={styles.secondaryBtn}
                  disabled={isLoggingOut}
                  onClick={() => {
                    void handleSignOut()
                  }}
                >
                  Выйти
                </button>
              </div>
            </Card>
          </div>
        )
      }

      if (!canAccessAdminPanel(me.data)) {
        return (
          <div className={styles.gate}>
            <Card title='Доступ ограничен' className={styles.card}>
              <p className={styles.text}>
                Для входа в панель управления требуются права администратора или модератора.
              </p>
              <div className={styles.actions}>
                <button
                  type='button'
                  className={styles.secondaryBtn}
                  disabled={isLoggingOut}
                  onClick={() => {
                    void handleSignOut()
                  }}
                >
                  {isLoggingOut ? 'Выход...' : 'Выйти из аккаунта'}
                </button>
              </div>
            </Card>
          </div>
        )
      }

      return <Outlet />
    }
    default:
      return assertNever(status)
  }
}

interface CapabilityGuardProps {
  required: readonly UserCapability[]
  children: ReactNode
}

export const CapabilityGuard = ({ required, children }: CapabilityGuardProps) => {
  const me = useMe()
  if (!hasAnyCapability(me.data, required)) {
    return (
      <div className={styles.gate}>
        <Card title='Недостаточно прав' className={styles.card}>
          <p className={styles.text}>
            У вашей учётной записи нет полномочий для просмотра этого раздела.
          </p>
        </Card>
      </div>
    )
  }
  return <>{children}</>
}
