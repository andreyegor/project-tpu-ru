import type { ReactElement, ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import styles from './MyPlatformPage.module.css'
import { canCreateProjects, useMe, usePreferencesStore } from '@/entities/user'
import { useCurrentCheckpoints, getDaysUntilCheckpoint, isCheckpointPassed, type Checkpoint } from '@/entities/checkpoint'
import { assertNever } from '@/shared/lib'
import { Banner } from '@/shared/ui/banner'
import { Callout } from '@/shared/ui/callout'
import { FilledButton } from '@/shared/ui/elements/buttons'
import { ROUTES } from '@/shared/config'
import { formatDaysLeft, mapDateToLocalString } from '@/shared/lib/date'

export const getBannerStatus = (checkpoints: Checkpoint[] | undefined): 'recruiting' | 'in-progress' | 'ended' => {
  if (!checkpoints || checkpoints.length === 0) return 'in-progress'
  const firstCheckpoint = checkpoints[0]
  const lastCheckpoint = checkpoints[checkpoints.length - 1]
  if (!isCheckpointPassed(firstCheckpoint)) return 'recruiting'
  if (isCheckpointPassed(lastCheckpoint)) return 'ended'
  return 'in-progress'
}

export const getBannerInfo = (
  status: 'recruiting' | 'in-progress' | 'ended',
  checkpoints: Checkpoint[] | undefined
): { title: string; description?: string; badgeText?: ReactNode } => {
  if (!checkpoints || checkpoints.length === 0) {
    return {
      title: 'Добро пожаловать!'
    }
  }

  switch (status) {
    case 'recruiting': {
      const seasonDeadline = mapDateToLocalString(checkpoints[0].deadline)
      const daysLeft = getDaysUntilCheckpoint(checkpoints[0]) ?? 0
      return {
        title: 'Набор на проекты открыт!',
        description: `Общий набор сезона до ${seasonDeadline} — сроки отдельных проектов могут отличаться`,
        badgeText: (
          <>
            <span className={styles.light}>До конца набора</span> {formatDaysLeft(daysLeft)}
          </>
        )
      }
    }
    case 'ended':
      return {
        title: 'Сезон закончился',
        description: 'Мы вовсю готовим новые проекты, не пропусти начало сезона!'
      }
    case 'in-progress':
      return {
        title: 'Набор на проекты закончился',
        description: 'Работа над проектами идёт полным ходом',
        badgeText: (
          <>
            <span className={styles.light}>Защита через</span>{' '}
            {formatDaysLeft(getDaysUntilCheckpoint(checkpoints[checkpoints.length - 1]) ?? 0)}
          </>
        )
      }
    default:
      return assertNever(status)
  }
}

export function MyPlatformBanner({ children }: { children?: ReactElement }) {
  const navigate = useNavigate()
  const { data: me } = useMe()
  const preferredRoleType = usePreferencesStore(s => s.preferredRoleType)
  const { data: currentCheckpoint } = useCurrentCheckpoints()
  const checkpoints = currentCheckpoint?.checkpoints
  const bannerStatus = getBannerStatus(checkpoints)
  const hasCreatePermission = canCreateProjects(me)

  switch (preferredRoleType) {
    case 'Student':
      return (
        <Banner
          className={styles.banner}
          {...getBannerInfo(bannerStatus, checkpoints)}
          mainSlot={
            bannerStatus === 'recruiting' ? (
              <FilledButton className={styles.button} textButton='Выбрать проекты' onClick={() => void navigate(ROUTES.PROJECTS.RECRUITMENT)} />
            ) : bannerStatus === 'in-progress' ? (
              <FilledButton className={styles.button} textButton='Проекты в работе' onClick={() => void navigate(ROUTES.PROJECTS.IN_PROGRESS)} />
            ) : undefined
          }
          role={'Student'}
        >
          {children}
        </Banner>
      )
    case 'Curator':
      return (
        <Banner
          className={styles.banner}
          title='Создавайте проекты и ведите команды'
          description={
            hasCreatePermission
              ? 'Создавайте кейсы и привлекайте мотивированных студентов ТПУ'
              : 'У вас есть доступ к управлению командами. Для создания новых проектов обратитесь к администратору.'
          }
          mainSlot={
            hasCreatePermission ? (
              <FilledButton
                className={styles.button}
                textButton='Создать новый проект'
                onClick={() => void navigate(ROUTES.PROJECTS.CREATE)}
              />
            ) : undefined
          }
          role={'Curator'}
        >
          {children}
        </Banner>
      )
    case 'Moderator':
      return (
        <Banner
          className={styles.banner}
          title='Верификация проектов и стандарты в системе'
          mainSlot={
            <Callout>
              Ваш контроль задаёт уровень всей платформы. Внимательно проверяйте входящие заявки, чтобы открывать дорогу только качественным
              проектам.
            </Callout>
          }
          role={'Moderator'}
        >
          {children}
        </Banner>
      )
    case null:
      return null
    default:
      return assertNever(preferredRoleType)
  }
}
