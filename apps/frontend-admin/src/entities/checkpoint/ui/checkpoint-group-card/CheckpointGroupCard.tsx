import type { ComponentPropsWithoutRef, ReactElement } from 'react'
import styles from './CheckpointGroupCard.module.css'
import type { CheckpointGroup } from '../../model/types'
import { CheckpointRow } from '../checkpoint-row/CheckpointRow'

interface CheckpointGroupCardProps extends ComponentPropsWithoutRef<'div'> {
  group: CheckpointGroup
  actions?: ReactElement
  headerBadge?: string
}

export function CheckpointGroupCard({
  group,
  actions,
  headerBadge,
  children,
  className,
  ...props
}: CheckpointGroupCardProps) {
  const sorted = [...group.checkpoints].sort(
    (a, b) => a.deadline.getTime() - b.deadline.getTime()
  )
  const hasTitle = Boolean(group.title?.trim())

  return (
    <div className={`${styles.container} ${className ?? ''}`} {...props}>
      <div className={styles.body}>
        <div className={styles.main}>
          {hasTitle || headerBadge ? (
            <div className={styles.titleBlock}>
              {hasTitle && <h5 className={styles.title}>{group.title}</h5>}
              {headerBadge && <span className={styles.badge}>{headerBadge}</span>}
            </div>
          ) : null}
          <ul className={styles.list}>
            {sorted.map(c => (
              <li key={`${c.title}-${c.deadline.toISOString()}`}>
                <CheckpointRow checkpoint={c} />
              </li>
            ))}
          </ul>
        </div>
        {actions && <div className={styles.actions}>{actions}</div>}
      </div>
      {children}
    </div>
  )
}
