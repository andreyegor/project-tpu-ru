import clsx from 'clsx'
import { useMemo } from 'react'
import { useNavigate } from 'react-router-dom'
import { useQueries } from '@tanstack/react-query'
import styles from './StagesWidget.module.css'
import { getStageCards, type StagesData } from '../model/getStageCards'
import { ChevronRightIcon, FeedbackIcon, FolderIcon, LikeIcon } from '@/shared/ui/icons'
import { assertNever } from '@/shared/lib'
import { ROUTES } from '@/shared/config'
import { isManagerRole, useMe, usePreferencesStore } from '@/entities/user'
import { useModerationComplaints } from '@/entities/complaint'
import {
  useParticipatingProjects,
  useLikedProjects,
  useCuratedProjects,
  useProjects,
  isActiveParticipatingProject,
} from '@/entities/project'
import {
  useApplications,
  getApplications,
  applicationKeys
} from '@/entities/application'

const getName = (type: StagesData['type']) => {
  switch (type) {
    case 'projects':
      return 'Мои проекты'
    case 'feedback':
      return 'Мои отклики'
    case 'likes':
      return 'Понравились'
    case 'moderator-projects':
      return 'Модерация проектов'
    case 'moderator-requests':
      return 'Входящие жалобы'
    case 'curator-projects':
      return 'Управление проектами'
    case 'curator-requests':
      return 'Входящие заявки'
    default:
      assertNever(type)
  }
}

const getIcon = (type: StagesData['type']) => {
  switch (type) {
    case 'projects':
      return <FolderIcon className={styles.icon} />
    case 'feedback':
      return <FeedbackIcon className={styles.icon} />
    case 'likes':
      return <LikeIcon className={styles.icon} />
    case 'moderator-projects':
      return <FolderIcon className={styles.icon} />
    case 'moderator-requests':
      return <FolderIcon className={styles.icon} />
    case 'curator-projects':
      return <FolderIcon className={styles.icon} />
    case 'curator-requests':
      return <FolderIcon className={styles.icon} />
    default:
      assertNever(type)
      return null
  }
} // TODO заменить иконки

const getLink = (type: StagesData['type']) => {
  switch (type) {
    case 'projects':
      return ROUTES.ACTIVITY.MY_PROJECTS
    case 'feedback':
      return ROUTES.ACTIVITY.MY_APPLICATIONS
    case 'likes':
      return ROUTES.ACTIVITY.FAVORITES
    case 'moderator-projects':
      return ROUTES.MODERATION.PROJECTS
    case 'moderator-requests':
      return ROUTES.MODERATION.COMPLAINTS
    case 'curator-projects':
      return ROUTES.MANAGE.PROJECTS
    case 'curator-requests':
      return ROUTES.MANAGE.TEAMS
    default:
      assertNever(type)
      return ROUTES.MAIN
  }
}

export const StagesWidget = () => {
  const navigate = useNavigate()
  const { preferredRoleType: roleType } = usePreferencesStore()
  const { data: me } = useMe()
  const canManageComplaints = Boolean(me?.capabilities?.includes('CanManageUserComplaints'))

  const isStudent = roleType === 'Student'
  const isCurator = isManagerRole(roleType)
  const isModerator = roleType === 'Moderator'

  const { data: participatingData, isLoading: isParticipatingLoading } = useParticipatingProjects(
    { limit: 100 },
    isStudent
  )
  const { data: applicationsData, isLoading: isApplicationsLoading } = useApplications(
    { mode: 'AsStudent', type: 'Application', offset: 0, limit: 100 },
    isStudent
  )
  const { data: likedData, isLoading: isLikedLoading } = useLikedProjects(
    {},
    isStudent
  )

  const { data: managedData, isLoading: isManagedLoading } = useCuratedProjects(
    { limit: 100 },
    isCurator
  )

  // Архив/NotImplemented/Completed/Rejected не входят ни в счётчик проектов,
  // ни в выборку заявок — только «живые» managed-проекты куратора.
  const managedProjectsList = useMemo(
    () =>
      isCurator
        ? (managedData?.projects ?? []).filter(isActiveParticipatingProject)
        : [],
    [isCurator, managedData?.projects]
  )

  const applicationQueries = useQueries({
    queries: managedProjectsList.map(project => ({
      queryKey: applicationKeys.list({ mode: 'AsOwner', projectId: project.id, offset: 0, limit: 100 }),
      queryFn: () => getApplications({ mode: 'AsOwner', projectId: project.id, offset: 0, limit: 100 }),
      enabled: isCurator && !!project.id
    }))
  })

  const { data: allProjectsData } = useProjects(
    { limit: 100 },
    isCurator
  )
  const { data: pendingProjectsData, isLoading: isPendingProjectsLoading } = useProjects(
    { status: ['Pending'], limit: 1 },
    isModerator
  )
  const { data: pendingComplaintsData, isLoading: isPendingComplaintsLoading } = useModerationComplaints(
    { offset: 0, limit: 1 },
    isModerator && canManageComplaints
  )

  if (!roleType) return null

  const isCardLoading = (type: StagesData['type']) => {
    switch (type) {
      case 'projects':
        return !participatingData && isParticipatingLoading
      case 'feedback':
        return !applicationsData && isApplicationsLoading
      case 'likes':
        return !likedData && isLikedLoading
      case 'curator-projects':
        return !managedData && isManagedLoading
      case 'curator-requests':
        return (!managedData && isManagedLoading) || applicationQueries.some(q => !q.data && q.isLoading)
      case 'moderator-projects':
        return !pendingProjectsData && isPendingProjectsLoading
      case 'moderator-requests':
        return !pendingComplaintsData && isPendingComplaintsLoading
      default:
        return false
    }
  }

  const stagesData = getStageCards(roleType, {
    participatingData,
    applicationsData,
    likedData,
    managedData,
    managedProjectsList,
    allProjects: allProjectsData?.projects,
    applicationQueries,
    pendingProjectsData,
    canManageComplaints,
    pendingComplaintsTotal: pendingComplaintsData?.total,
  })

  return (
    <div className={styles.mainContainer}>
      {stagesData.map(card => {
        const loading = isCardLoading(card.type)
        return (
          <div key={card.type} className={styles.cardBody} onClick={() => void navigate(getLink(card.type))}>
            <header className={styles.cardHeader}>
              <span className={styles.count}>{loading ? '—' : card.count}</span>
              {getIcon(card.type)}
            </header>
            <footer className={styles.cardFooter}>
              <h4 className={clsx(styles.label, card.notification && styles.notification)}>{getName(card.type)}</h4>
              <div className={styles.wrapper}>
                <p className={styles.snippet}>{loading ? 'Загрузка...' : card.snippet}</p>
                <ChevronRightIcon className={styles.arrowIcon} />
              </div>
            </footer>
          </div>
        )
      })}
    </div>
  )
}
