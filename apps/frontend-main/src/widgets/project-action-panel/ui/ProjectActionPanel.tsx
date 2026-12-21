import { useLocation, useNavigate } from 'react-router-dom'
import { useToggleLikeProject } from '@/features/like-project'
import { isActiveApplication, myApplicationsParams, useApplications } from '@/entities/application'
import {
  getPublicProjectStatus,
  isProjectCourseEligible,
  getCourseRestrictionText,
  ProjectPublicStatusLabel,
  useIsInOtherProject,
  useProjectLimitReached,
  type ProjectCardData
} from '@/entities/project'
import { useAuthStore, useMe } from '@/entities/user'
import { FloatingPanel } from '@/shared/ui/floating-panel'
import { useMobileChrome } from '@/shared/lib'
import { ROUTES } from '@/shared/config'

interface ProjectActionPanelProps {
  project: ProjectCardData
  /** Открыть шторку выбора компетенции. */
  onOpenCompetencies: () => void
  /** Открыть шторку со своими заявками. */
  onOpenApplications: () => void
  /** Гость или незаполненный профиль: вместо шторки показываем подсказку. */
  onBlocked: (reason: 'guest' | 'profile') => void
  onShowPoints: () => void
  onLeaveReview?: () => void
  onShare: () => void
  /** Профиль заполнен — иначе откликнуться нельзя. */
  isProfileFilled: boolean
}

export function ProjectActionPanel({
  project,
  onOpenCompetencies,
  onOpenApplications,
  onBlocked,
  onShowPoints,
  onShare,
  isProfileFilled
}: ProjectActionPanelProps) {
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const { panelTransform, panelAnimate, panelHidden } = useMobileChrome(true, pathname)

  const { mutate: toggleLike, isPending: isLikePending } = useToggleLikeProject(project.liked)
  const status = useAuthStore(state => state.status)
  const { data: me } = useMe()
  const isGuest = status !== 'authenticated' && status !== 'loading'

  const publicStatus = getPublicProjectStatus(project)
  const isRecruitmentPhase = publicStatus === 'Recruiting' || publicStatus === 'RecruitmentCompleted'

  const userGrade = me?.grade ? Number(me.grade) : null
  const isCourseEligible = !isGuest && userGrade !== null ? isProjectCourseEligible(project?.type, userGrade) : true
  const courseRestrictionText = getCourseRestrictionText(project?.type)

  const { data: applications } = useApplications(myApplicationsParams(project.id), status === 'authenticated')
  const myActive = (applications?.applications ?? []).filter(isActiveApplication)
  const hasPending = myActive.some(a => a.status === 'pending')

  const isOwner = Boolean(me && project.ownerId === Number(me.id))
  const isTeamMember = Boolean(
    me &&
      (project.roles.some(role => role.placeUserIds?.includes(Number(me.id))) ||
        myActive.some(a => a.status === 'approved'))
  )

  const crossProjectMatters = !isGuest && isRecruitmentPhase && !isOwner
  const isInOtherProject = useIsInOtherProject(project.id, crossProjectMatters && !isTeamMember)
  const limitReached = useProjectLimitReached(project.id, crossProjectMatters && !isTeamMember)

  const handleApply = () => {
    if (isGuest) return onBlocked('guest')
    if (!isProfileFilled) return onBlocked('profile')
    onOpenCompetencies()
  }

  const projectStatus = <ProjectPublicStatusLabel status={publicStatus} variant="panel" />

  const center = (() => {
    /* ── Владелец проекта ────────────────────────────────────────────── */
    if (isOwner) {
      if (isRecruitmentPhase) {
        return (
          <FloatingPanel.Action tone="violet" onClick={() => void navigate(ROUTES.MANAGE.TEAMS)}>
            Управление командой
          </FloatingPanel.Action>
        )
      }
      if (publicStatus === 'InProgress') {
        return (
          <FloatingPanel.Action tone="green" onClick={() => void navigate(ROUTES.MANAGE.GRADES)}>
            Оценить команду
          </FloatingPanel.Action>
        )
      }
      return projectStatus
    }

    /* ── Фазы проекта ────────────────────────────────────────────────── */

    if (publicStatus === 'Completed' || publicStatus === 'Archived') {
      if (!isTeamMember) return projectStatus
      return (
        <FloatingPanel.Action tone="green" onClick={onShowPoints}>
          Смотреть баллы
        </FloatingPanel.Action>
      )
    }

    if (publicStatus === 'InProgress') {
      return isTeamMember ? (
        <FloatingPanel.Action tone="green" onClick={onShowPoints}>
          Смотреть баллы
        </FloatingPanel.Action>
      ) : (
        projectStatus
      )
    }

    if (!isRecruitmentPhase) return projectStatus

    /* ── Личные состояния внутри набора ──────────────────────────────── */

    if (hasPending) {
      return (
        <FloatingPanel.Applied actionText="Посмотреть" onAction={onOpenApplications}>
          Вы откликнулись
        </FloatingPanel.Applied>
      )
    }

    if (isTeamMember) {
      return <FloatingPanel.Note>Вы в команде</FloatingPanel.Note>
    }

    if (isInOtherProject) return <FloatingPanel.Note>Вы уже в другом проекте</FloatingPanel.Note>

    if (limitReached) {
      return (
        <FloatingPanel.Action tone="locked" onClick={onOpenCompetencies}>
          Посмотреть компетенции
        </FloatingPanel.Action>
      )
    }

    if (!isCourseEligible && userGrade) {
      return <FloatingPanel.Note>{courseRestrictionText}</FloatingPanel.Note>
    }

    if (publicStatus === 'RecruitmentCompleted') return projectStatus

    return (
      <FloatingPanel.Action tone="violet" onClick={handleApply}>
        Выбрать компетенцию
      </FloatingPanel.Action>
    )
  })()

  const canFavorite = isRecruitmentPhase && !isTeamMember && !isOwner && myActive.length === 0

  return (
    <FloatingPanel transform={panelTransform} animate={panelAnimate} hidden={panelHidden}>
      <FloatingPanel.Back fallback={ROUTES.PROJECTS.RECRUITMENT} />
      {center}
      {canFavorite ? (
        <FloatingPanel.Favorite active={project.liked} disabled={isLikePending} onClick={() => toggleLike(project.id)} />
      ) : (
        <FloatingPanel.Share onClick={onShare} />
      )}
    </FloatingPanel>
  )
}
