import styles from './CheckpointGroupCard.module.css'
import s from './CheckpointGroupCardSkeleton.module.css'
import { TextSkeleton } from '@/shared'

export function CheckpointGroupCardSkeleton() {
  return (
    <div className={`${styles.container} ${s.container}`}>
      <div className={styles.body}>
        <div className={styles.list}>
          <TextSkeleton rows={3} />
        </div>
        <TextSkeleton className={s.actions} />
      </div>
    </div>
  )
}
