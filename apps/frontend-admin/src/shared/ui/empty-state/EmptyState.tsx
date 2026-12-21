import { SearchIcon } from '../../assets'
import styles from './EmptyState.module.css'

interface EmptyStateProps {
  title: string
  hint?: string
  tone?: 'neutral' | 'error'
  className?: string
}

function AlertGlyph() {
  return (
    <svg viewBox='0 0 24 24' fill='none' aria-hidden='true'>
      <circle cx='12' cy='12' r='9' stroke='currentColor' strokeWidth='2' />
      <path d='M12 7.5v5.5' stroke='currentColor' strokeWidth='2' strokeLinecap='round' />
      <circle cx='12' cy='16.5' r='1.2' fill='currentColor' />
    </svg>
  )
}

export function EmptyState({ title, hint, tone = 'neutral', className }: EmptyStateProps) {
  return (
    <div
      className={`${styles.container} ${tone === 'error' ? styles.error : ''} ${className ?? ''}`}
      role={tone === 'error' ? 'alert' : 'status'}
    >
      <span className={styles.icon}>{tone === 'error' ? <AlertGlyph /> : <SearchIcon aria-hidden='true' />}</span>
      <p className={styles.title}>{title}</p>
      {hint ? <p className={styles.hint}>{hint}</p> : null}
    </div>
  )
}
