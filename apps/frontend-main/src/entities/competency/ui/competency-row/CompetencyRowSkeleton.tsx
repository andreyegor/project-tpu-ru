import clsx from 'clsx'
import styles from './CompetencyRow.module.css'
import { ImageSkeleton, TextSkeleton } from '@/shared/ui/skeleton'

interface CompetencyRowSkeletonProps {
  className?: string
}

export function CompetencyRowSkeleton({ className }: CompetencyRowSkeletonProps) {
  return (
    <div className={clsx(styles.competency, className)} aria-hidden="true">
      <ImageSkeleton className={styles.icon} />
      <TextSkeleton className={styles.label} />
    </div>
  )
}
