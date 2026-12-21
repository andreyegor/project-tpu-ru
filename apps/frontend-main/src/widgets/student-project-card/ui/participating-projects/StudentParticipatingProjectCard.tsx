import clsx from 'clsx'
import { Link, useNavigate } from 'react-router-dom'
import styles from './StudentParticipatingProjectCard.module.css'
import { CompetencyRow, isPseudoRole, useCompetencies } from '@/entities/competency'
import { PartnerRow } from '@/entities/partner'
import {
  getMemberRoleName,
  getProjectDates,
  getPublicProjectStatus,
  getScoreWord,
  getStudentProjectHours,
  ProjectCardHorizontal,
  ProjectCardTeam,
  ProjectPublicStatusLabel,
  useProjectTeam,
  useProjectTimesheetSummary,
  type ProjectCardData
} from '@/entities/project'
import { Avatar, getAvatarRoleInfo, TeamUserCard, useMe, useUserById } from '@/entities/user'
import { getSortedTags, TagBadgeList } from '@/entities/tag'
import { buildRoute, ROUTES } from '@/shared/config'
import { CalendarIcon, ChevronRightIcon } from '@/shared/ui/icons'
import { mapDateToLocalString } from '@/shared/lib/date'
import { OutlineButton } from '@/shared/ui/elements/buttons'
import { useModalStore } from '@/shared/model'

interface StudentParticipatingProjectCardProps {
  project: ProjectCardData
  competencyId?: string
  className?: string
  studentId?: number
}

export function StudentParticipatingProjectCard({ project, competencyId, className, studentId }: StudentParticipatingProjectCardProps) {
  const { data: curator } = useUserById(project?.ownerId)
  const { data: team = [] } = useProjectTeam(project?.id, Boolean(project?.id))
  const { data: timesheetSummary, isLoading: isTimesheetLoading } = useProjectTimesheetSummary(project?.id, Boolean(project?.id))
  const { data: competencies } = useCompetencies()
  const { data: me, isLoading: isMeLoading } = useMe()
  const navigate = useNavigate()
  const openModal = useModalStore(state => state.openModal)

  if (!project) return null

  const myUserId = me?.id ? Number(me.id) : undefined
  const effectiveUserId = studentId ?? myUserId
  const isMyCard = !studentId || studentId === myUserId

  const placedRole = effectiveUserId
    ? project.roles?.find(r => r.placeUserIds?.includes(effectiveUserId))?.meta?.name
    : undefined
  const roleForCompetency = project.roles?.find(r => r.roleTypeId === competencyId || r.roleId === competencyId)
  const targetCompetency = competencies?.find(c => c.id === competencyId || (roleForCompetency && c.id === roleForCompetency.roleTypeId))
  const memberRole = effectiveUserId ? getMemberRoleName(effectiveUserId, project) : undefined
  const validMemberRole = memberRole && !isPseudoRole(memberRole) ? memberRole : undefined

  const rawRoleName =
    placedRole ||
    targetCompetency?.name ||
    roleForCompetency?.meta?.name ||
    validMemberRole ||
    project.roles?.[0]?.meta?.name ||
    ''

  const roleName = isPseudoRole(rawRoleName) ? '' : rawRoleName

  const { opening: openingDate, closure: closureDate } = getProjectDates(project.checkpoints?.checkpoints || [])

  const isClosed = project.status === 'Completed' || project.status === 'NotImplemented' || project.status === 'Archived'

  const isScoreLoading = !timesheetSummary && (isTimesheetLoading || (!studentId && isMeLoading))
  const studentHours = getStudentProjectHours(timesheetSummary, effectiveUserId)

  const openHoursTable = (e: React.MouseEvent) => {
    // вся карточка — ссылка на проект, клик по кнопке не должен туда уводить
    e.stopPropagation()
    openModal('MY_PROJECT_HOURS', {
      projectId: project.id,
      title: project.meta.title,
      // компетенция — та же, что в карточке: по месту, которое я занимаю в роли проекта
      competency: { id: '', name: roleName },
      deadline: closureDate
    })
  }

  return (
    <ProjectCardHorizontal
      className={clsx(styles.card, className)}
      project={project}
      onClick={() => {
        navigate(`${ROUTES.PROJECTS.BASE}/${project.id}`)
      }}
      headerSlot={
        <div className={styles.header}>
          <TagBadgeList tags={getSortedTags(project.tags, project.primaryTag)} visibleCount={2} />
          <ProjectPublicStatusLabel status={getPublicProjectStatus(project)} />
        </div>
      }
      mainSlot={project.partner ? <PartnerRow partner={project.partner} /> : undefined}
      sideSlot={
        <div className={styles.sideSlot}>
          <div className={styles.headerSide}>
            {team.length > 0 && (
              <div className={styles.block}>
                <p>Команда:</p>
                <ProjectCardTeam members={team} max={3} label="" project={project} />
              </div>
            )}
            {roleName && (
              <div className={styles.block}>
                <p>Компетенция:</p>
                <CompetencyRow
                  role={roleName}
                  className={styles.competencyText}
                />
              </div>
            )}
          </div>
          {curator && (
            <div className={styles.block}>
              <p>Наставник:</p>
              <TeamUserCard
                userId={curator.id}
                avatar={
                  <Avatar
                    userId={curator.id}
                    picture={curator.profilePicture}
                    fallbackType={getAvatarRoleInfo(curator.roles)?.fallback || 'user'}
                    size="36px"
                    strokeColor="grey"
                  />
                }
                firstName={curator.meta?.firstName || ''}
                lastName={curator.meta?.lastName || ''}
                nameTextStyle="bodySmall"
                nameSubtextStyle="OS-12-350"
                nameStyle="normal"
              />
            </div>
          )}
        </div>
      }
      footerSlot={
        <div className={styles.footer}>
          {isClosed && openingDate && closureDate && (
            <div className={styles.dates}>
              <CalendarIcon />
              <p className={styles.label}>
                {mapDateToLocalString(openingDate, { digitsOnly: true })} – {mapDateToLocalString(closureDate, { digitsOnly: true })}
              </p>
            </div>
          )}
          <div className={styles.summary}>
            {
              !studentId && <Link className={styles.link} to={buildRoute.project(project.id)}>
                Перейти к проекту <ChevronRightIcon />
              </Link>
            }
            {
              !studentId ? (<div className={clsx(styles.results, isClosed && styles.closed)}>
                <p className={styles.points}>
                  {isClosed && <span className={styles.preface}>{isMyCard ? 'Ваш результат:' : 'Результат:'}</span>}
                  <span className={styles.score}>
                  <span className={styles.strong}>{isScoreLoading ? '—' : studentHours}</span>
                    {isScoreLoading ? ' баллов' : getScoreWord(studentHours)}
                </span>
                </p>
                  <button type="button" className={styles.sheetButton} onClick={openHoursTable}>
                    Посмотреть таблицу
                  </button>
              </div>) : (
                <div className={styles.resultsLabel}>
                  <p>Результат:</p>
                  <p><strong>{isScoreLoading ? '—' : studentHours}</strong> баллов</p>
                </div>

              )
            }
            {
              studentId && <OutlineButton
                textButton={'Посмотреть проект'}
              />
            }
          </div>
        </div>
      }
    />
  )
}
