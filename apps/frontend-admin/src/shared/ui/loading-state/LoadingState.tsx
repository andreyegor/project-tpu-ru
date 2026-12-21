import styles from './LoadingState.module.css'
import { Logo } from '../logo/Logo'
import { Spinner } from '../spinner/Spinner'

interface LoadingStateProps {
  label?: string
  variant?: 'fullscreen' | 'section' | 'inline'
  className?: string
}

export function LoadingState({ label, variant = 'section', className }: LoadingStateProps) {
  if (variant === 'fullscreen') {
    return (
      <div className={`${styles.fullscreen} ${className ?? ''}`} role='status' aria-live='polite'>
        <div className={styles.fullscreenCard}>
          <Logo />
          <div className={styles.row}>
            <Spinner className={styles.mediumSpinner} />
            <span className={styles.label}>{label ?? 'Загрузка...'}</span>
          </div>
        </div>
      </div>
    )
  }

  if (variant === 'inline') {
    return (
      <div className={`${styles.inline} ${className ?? ''}`} role='status' aria-live='polite'>
        <Spinner className={styles.smallSpinner} />
        {label ? <span className={styles.label}>{label}</span> : null}
      </div>
    )
  }

  return (
    <div className={`${styles.section} ${className ?? ''}`} role='status' aria-live='polite'>
      <Spinner className={styles.mediumSpinner} />
      {label ? <span className={styles.label}>{label}</span> : null}
    </div>
  )
}
