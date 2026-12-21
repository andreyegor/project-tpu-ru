import { useState } from 'react'
import styles from './LoginPage.module.css'
import { pkceService } from '@/features/auth'
import { Logo, Spinner } from '@/shared'

export const LoginPage = () => {
  const [isRedirecting, setIsRedirecting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const handleLogin = async (): Promise<void> => {
    setError(null)
    setIsRedirecting(true)
    try {
      await pkceService.startAuth()
    } catch (err) {
      console.error('Не удалось начать авторизацию:', err)
      setError('Не удалось открыть страницу входа ТПУ. Попробуйте ещё раз.')
      setIsRedirecting(false)
    }
  }

  return (
    <main className={styles.mainContainer}>
      <div className={styles.panel}>
        <div className={styles.brandHeader}>
          <Logo />
        </div>

        <div className={styles.divider} />

        <div className={styles.copy}>
          <h1 className={styles.title}>Вход в панель управления</h1>
          <p className={styles.subtitle}>
            Для администраторов, модераторов, РООП и кураторов витрины проектов ТПУ.
          </p>
        </div>

        {error ? (
          <div className={styles.errorBox} role='alert'>
            {error}
          </div>
        ) : null}

        <button
          type='button'
          className={styles.loginButton}
          disabled={isRedirecting}
          onClick={() => {
            void handleLogin()
          }}
        >
          {isRedirecting ? (
            <>
              <Spinner className={styles.spinner} />
              <span>Перенаправление...</span>
            </>
          ) : (
            'Войти через ТПУ'
          )}
        </button>
      </div>
    </main>
  )
}
