import clsx from 'clsx'
import type { AuthErrorInfo } from '@/entities/user'
import { FilledButton, OutlineButton } from '@/shared/ui/elements/buttons'
import styles from './AuthStatusScreen.module.css'

export interface AuthStatusScreenProps {
  mode: 'redirecting' | 'exchanging' | 'error'
  error?: AuthErrorInfo | null
  overlay?: boolean
  onRetry?: () => void
  onGoToCatalog?: () => void
}

const LOADING_SUBTITLE: Record<'redirecting' | 'exchanging', string> = {
  redirecting: 'Переходим на страницу входа ТПУ…',
  exchanging: 'Проверяем авторизацию…',
}

export function AuthStatusScreen({
  mode,
  error,
  overlay = false,
  onRetry,
  onGoToCatalog,
}: AuthStatusScreenProps) {
  const isError = mode === 'error'

  return (
    <div
      className={clsx(styles.container, overlay && styles.overlay)}
      role={isError ? 'alert' : 'status'}
      aria-live={isError ? 'assertive' : 'polite'}
    >
      {isError ? (
        <>
          <h1 className={styles.title}>Ошибка входа</h1>
          <p className={styles.message}>{error?.title ?? 'Не удалось выполнить вход'}</p>
          <p className={styles.subtitle}>
            {error?.description ?? 'Попробуйте повторить попытку позже.'}
          </p>
          {(onRetry || onGoToCatalog) && (
            <div className={styles.actions}>
              {onRetry && (
                <FilledButton onClick={onRetry} textButton="Попробовать снова" />
              )}
              {onGoToCatalog && (
                <OutlineButton onClick={onGoToCatalog} textButton="Вернуться в каталог" />
              )}
            </div>
          )}
        </>
      ) : (
        <>
          <h1 className={styles.title}>Вход</h1>
          <p className={styles.subtitle}>{LOADING_SUBTITLE[mode]}</p>
          <div className={styles.dots} aria-hidden="true">
            <span />
            <span />
            <span />
          </div>
        </>
      )}
    </div>
  )
}
