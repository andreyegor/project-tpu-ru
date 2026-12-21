import clsx from 'clsx'
import CheckIcon from '../icons/check.svg?react'
import styles from './StepProgressBadge.module.css'

interface ProgressBadgeProps {
  step: number,
  progress: number
}

export const StepProgressBadge = ({step, progress} : ProgressBadgeProps) => {
  const radius = 14;
  const circumference = 2 * Math.PI * radius;

  const visiblePercent = 0.8;
  const trackLength = circumference * visiblePercent;

  const offset = trackLength - (progress / 100) * trackLength;

  if (progress === 100) {
    return <div className={clsx(styles.badgeBase, styles.completeBadge)}>
      <CheckIcon/>
    </div>
  }

  if (progress === 0) {
    return <div className={clsx(styles.badgeBase, styles.stepBadge)}>
      {step}
    </div>
  }

  return (
    <div className={clsx(styles.badgeBase, styles.progressBadge)}>
      <svg className={styles.svg} viewBox="0 0 32 32">
        <circle
          cx="16"
          cy="16"
          r={radius}
          className={styles.track}
          strokeDasharray={`${trackLength} ${circumference}`}
        />

        <circle
          cx="16"
          cy="16"
          r={radius}
          className={styles.progress}
          strokeDasharray={`${trackLength} ${circumference}`}
          strokeDashoffset={offset}
        />
      </svg>

      <span className={styles.text}>{progress}</span>
    </div>
  )
}
