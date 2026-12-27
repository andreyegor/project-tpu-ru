import clsx from 'clsx'
import { useEffect, useRef } from 'react'
import styles from './CompetencyBadgeList.module.css'
import { CompetencyBadge } from '../competency-badge/CompetencyBadge'
import type { Competency } from '../../model/types'
import { getCompetencyPlural } from '../../lib/plurals'
import { updateScrollFade } from '@/shared/lib'

interface CompetencyBadgeListProps {
  competencies: Competency[]
  label?: string
  row?: boolean
  fixedRows?: boolean
  className?: string
}

export function CompetencyBadgeList({ competencies, label, row, fixedRows, className }: CompetencyBadgeListProps) {
  const wrapperRef = useRef<HTMLDivElement>(null)
  const listRef = useRef<HTMLDivElement>(null)

  const sortedCompetencies = [...competencies].sort(
    (a, b) => (b.relevance ?? 0) - (a.relevance ?? 0)
  )

  useEffect(() => {
    const list = listRef.current
    const wrapper = wrapperRef.current
    if (!list || !wrapper) return

    const handler = () => updateScrollFade(wrapper, list, row)
    const ro = new ResizeObserver(handler)

    handler()
    requestAnimationFrame(handler)
    list.addEventListener('scroll', handler, { passive: true })
    ro.observe(list)

    return () => {
      list.removeEventListener('scroll', handler)
      ro.disconnect()
    }
  }, [row, sortedCompetencies.length])

  return (
    <div className={clsx(styles.competencies, className)}>
      {label !== '' && <div className={styles.label}>{label ?? getCompetencyPlural(competencies.length)}</div>}
      <div className={clsx(styles.wrapper, row && styles.row, fixedRows && styles.fixedRows)} ref={wrapperRef}>
        <div className={styles.list} ref={listRef}>
          {sortedCompetencies.map(competency => (
            <CompetencyBadge key={competency.id} competency={competency} />
          ))}
        </div>
      </div>
    </div>
  )
}
