import clsx from 'clsx'
import type { MouseEventHandler } from 'react'
import styles from './CompetencyChip.module.css'
import type { Competency } from '../../model/types'

interface CompetencyChipProps {
  competency: Competency
  active?: boolean
  onClick?: MouseEventHandler<HTMLElement>
  className?: string
}

export function CompetencyChip({ competency, active, onClick, className }: CompetencyChipProps) {
  if (onClick) {
    return (
      <button
        type="button"
        aria-pressed={Boolean(active)}
        className={clsx(styles.competency, active && styles.active, className)}
        data-text={competency.name}
        onClick={onClick}
      >
        {competency.name}
      </button>
    )
  }

  return (
    <div
      className={clsx(styles.competency, active && styles.active, className)}
      data-text={competency.name}
    >
      {competency.name}
    </div>
  )
}
