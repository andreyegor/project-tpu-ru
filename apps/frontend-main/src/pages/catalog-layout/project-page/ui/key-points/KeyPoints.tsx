import { parseDeadline, formatDeadline, getDaysUntil, getPluralDays } from '@/shared/lib/date';
import CalendarIcon from '@/shared/ui/icons/calendar.svg?react';
import CheckIcon from '@/shared/ui/icons/check.svg?react';
import ClockIcon from '@/shared/ui/icons/clock.svg?react'
import styles from './KeyPoints.module.css'
import clsx from "clsx";

interface KeyPoint {
  title: string;
  deadline: string; // DD-MM-YYYY
}

interface KeyPointsProps {
  checkpoints: KeyPoint[];
}

export const formatProjectDuration = (checkpoints: KeyPoint[]): string | null => {
  const timestamps = checkpoints
    .map(kp => parseDeadline(kp.deadline)?.getTime())
    .filter((t): t is number => typeof t === 'number' && !Number.isNaN(t))

  if (timestamps.length < 2) return null

  const min = Math.min(...timestamps)
  const max = Math.max(...timestamps)
  const diffDays = Math.round((max - min) / (1000 * 60 * 60 * 24))
  if (diffDays <= 0) return null

  if (diffDays < 14) {
    return `${diffDays} ${getPluralDays(diffDays)}`
  }

  if (diffDays < 30) {
    const weeks = Math.round(diffDays / 7)
    const mod10 = weeks % 10
    const mod100 = weeks % 100
    const unit = mod100 >= 11 && mod100 <= 19 ? 'недель' : mod10 === 1 ? 'неделя' : mod10 >= 2 && mod10 <= 4 ? 'недели' : 'недель'
    return `${weeks} ${unit}`
  }

  const months = Math.max(1, Math.round(diffDays / 30))
  const mod10 = months % 10
  const mod100 = months % 100
  const unit = mod100 >= 11 && mod100 <= 19 ? 'месяцев' : mod10 === 1 ? 'месяц' : mod10 >= 2 && mod10 <= 4 ? 'месяца' : 'месяцев'
  return `${months} ${unit}`
}

export const KeyPoints = ({ checkpoints }: KeyPointsProps) => {
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  const now = today.getTime();
  const durationLabel = formatProjectDuration(checkpoints);

  // Find the first checkpoint that is NOT completed (ui.e. deadline is in the future or today)
  const activeIndex = checkpoints.findIndex(kp => {
    const kpDate = parseDeadline(kp.deadline);
    if (!kpDate) return false;
    return kpDate.getTime() >= now;
  });

  // If all are completed, activeIndex will be -1
  const actualActiveIndex = activeIndex === -1 ? checkpoints.length : activeIndex;

  return (
    <div className={styles.keyPoints}>
      <div className={styles.header}>
        <p className={styles.title}>Ключевые точки</p>
        {durationLabel && (
          <div className={styles.leftTimeBlock}>
            <CalendarIcon />
            <p className={styles.leftTime}>{durationLabel}</p>
          </div>
        )}
      </div>

      <div className={styles.listKeyPoints}>
        {checkpoints.map((keyPoint, index) => {
          const isFirst = index === 0
          const isLast = index === checkpoints.length - 1

          // It is completed if it's before the actualActiveIndex
          const isCompleted = index < actualActiveIndex;
          const isActive = index === actualActiveIndex;

          const daysUntil = isActive ? getDaysUntil(keyPoint.deadline) : null
          const showCountdown = daysUntil !== null && daysUntil >= 0 && daysUntil <= 10

          const indexClass = [
            styles.index,
            isFirst ? styles.indexDiamond : '',
            isLast ? styles.indexCircle : '',
            isCompleted ? styles.completedIndex : '',
            isActive ? styles.activeIndex : '',
          ].join(' ')

          return (
            <div key={index} className={`${styles.keyPoint} ${isActive ? styles.keyBodyActive : ''} ${isCompleted ? styles.completed : ''}`}>
              <div className={indexClass}>

                {isActive ? (
                  <div className={styles.clockIcon}>
                    <ClockIcon color={'var(--color-blue)'} />
                  </div>
                ) : (
                  <p className={styles.indexNumber}>
                    {index + 1}
                  </p>)
                }

              </div>


              <div className={styles.keyInfo}>
                <p className={clsx(styles.keyTitle, isActive ? styles.keyTitleActive : '')}>
                  {keyPoint.title}
                </p>
                <p className={styles.keyDeadline}>
                  {isCompleted ? (
                    <span className={styles.completedText}>Завершено  <CheckIcon className={styles.checkIcon} /></span>
                  ) : (
                    <>
                      {formatDeadline(keyPoint.deadline)}
                      {showCountdown && (
                        <span className={styles.countdown}> (через <span className={styles.countdownDays}>{daysUntil} {getPluralDays(daysUntil!)}</span>)</span>
                      )}
                    </>
                  )}
                </p>
              </div>
            </div>
          )
        })}
      </div>
    </div>
  )
}