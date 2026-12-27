import { useEffect } from 'react'
import { useRouteError } from 'react-router-dom'
import styles from './RouteErrorBoundary.module.css'
import { isChunkLoadError, tryReloadOnChunkError } from '@/shared/lib'
import { ROUTES } from '@/shared/config'

export const RouteErrorBoundary = () => {
  const error = useRouteError()
  const isChunkError = isChunkLoadError(error)

  useEffect(() => {
    if (isChunkError) {
      tryReloadOnChunkError()
    }
  }, [isChunkError])

  const handleReload = () => {
    window.location.reload()
  }

  const handleGoToCatalog = () => {
    window.location.assign(ROUTES.PROJECTS.RECRUITMENT)
  }

  return (
    <div className={styles.wrapper}>
      <div className={styles.card} role="alert">
        <h1 className={styles.title}>Не удалось открыть страницу</h1>
        <p className={styles.description}>
          {isChunkError
            ? 'Похоже, приложение недавно обновилось или пропало соединение. Обновите страницу, чтобы загрузить актуальную версию.'
            : 'Произошла непредвиденная ошибка. Попробуйте обновить страницу или вернуться в каталог проектов.'}
        </p>
        <div className={styles.actions}>
          <button type="button" className={styles.primaryButton} onClick={handleReload}>
            Обновить страницу
          </button>
          <button type="button" className={styles.secondaryButton} onClick={handleGoToCatalog}>
            Перейти в каталог
          </button>
        </div>
      </div>
    </div>
  )
}
