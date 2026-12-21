import clsx from 'clsx'
import type { MouseEventHandler } from 'react'
import styles from './TagChip.module.css'
import type { Tag } from '../../model/types'

interface TagChipProps {
  tag: Tag
  active?: boolean
  onClick?: MouseEventHandler<HTMLElement>
  className?: string
}

export function TagChip({ tag, active, className, onClick }: TagChipProps) {
  if (onClick) {
    return (
      <button
        type="button"
        aria-pressed={Boolean(active)}
        className={clsx(styles.tag, active && styles.active, className)}
        onClick={onClick}
      >
        {tag.name}
      </button>
    )
  }

  return (
    <div className={clsx(styles.tag, active && styles.active, className)}>
      {tag.name}
    </div>
  )
}
