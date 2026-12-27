import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import styles from './SprintScoresModal.module.css'
import type { ParticipantRow } from '../lib/buildParticipantsReport'
import {
  getStatusTranslation,
  useProjectSprints,
  useProjectTimesheetSummary,
  type ProjectSprint,
  type StudentSprintSummary
} from '@/entities/project'
import { USER_CAPABILITIES, hasCapability, useMe, useUserScores } from '@/entities/user'
import {
  CloseButton,
  EmptyState,
  LoadingState,
  Modal,
  projectPath,
  userPath
} from '@/shared'

type SprintScoresModalProps = {
  participant: ParticipantRow | null
  onClose: () => void
}

type ViewMode = 'student' | 'team'

type MergedSprintRow = {
  sprintId: string
  startDate?: string
  endDate?: string
  isCurrent: boolean
  hoursByWeeks: number[]
  totalHours: number | null
}

function formatDate(dateStr?: string): string {
  if (!dateStr) return ''
  const [year, month, day] = dateStr.split('-')
  if (!year || !month || !day) return dateStr
  return `${day}.${month}.${year}`
}

function formatPeriod(startDate?: string, endDate?: string): string {
  if (!startDate && !endDate) return '—'
  if (startDate && endDate) return `${formatDate(startDate)} — ${formatDate(endDate)}`
  return formatDate(startDate || endDate)
}

export function SprintScoresModal({ participant, onClose }: SprintScoresModalProps) {
  const [selectedProjectId, setSelectedProjectId] = useState('')
  const [viewMode, setViewMode] = useState<ViewMode>('student')

  const projects = participant?.projects ?? []
  const activeMembership =
    projects.find(p => p.projectId === selectedProjectId) ?? projects[0] ?? null
  const activeProjectId = activeMembership?.projectId ?? ''

  const { data: me } = useMe()
  const canGradeAny = hasCapability(me, USER_CAPABILITIES.CanGradeAnySprintHours)
  const canViewAnyScores = hasCapability(me, USER_CAPABILITIES.CanViewAnyUserScores)

  const enabled = Boolean(participant && activeProjectId)
  const summaryQuery = useProjectTimesheetSummary(activeProjectId, enabled && canGradeAny)
  const sprintsQuery = useProjectSprints(activeProjectId, enabled)
  const scoresQuery = useUserScores(
    participant?.user.id,
    Boolean(participant) && (canViewAnyScores || me?.id === participant?.user.id)
  )

  const studentSummary = useMemo(() => {
    if (!participant || !summaryQuery.data) return null
    return (
      summaryQuery.data.students.find(s => s.studentId === participant.user.id) ?? null
    )
  }, [participant, summaryQuery.data])

  const mergedStudentRows = useMemo<MergedSprintRow[]>(() => {
    const sprintMetaMap = new Map<string, ProjectSprint>()
    for (const sprint of sprintsQuery.data ?? []) {
      sprintMetaMap.set(sprint.id, sprint)
    }

    const studentSprintMap = new Map<string, StudentSprintSummary>()
    for (const s of studentSummary?.sprints ?? []) {
      studentSprintMap.set(s.sprintId, s)
    }

    const orderedIds: string[] = []
    const seen = new Set<string>()
    for (const sprint of sprintsQuery.data ?? []) {
      if (!seen.has(sprint.id)) {
        seen.add(sprint.id)
        orderedIds.push(sprint.id)
      }
    }
    for (const s of studentSummary?.sprints ?? []) {
      if (!seen.has(s.sprintId)) {
        seen.add(s.sprintId)
        orderedIds.push(s.sprintId)
      }
    }

    return orderedIds.map(sprintId => {
      const meta = sprintMetaMap.get(sprintId)
      const entry = studentSprintMap.get(sprintId)
      return {
        sprintId,
        startDate: meta?.startDate,
        endDate: meta?.endDate,
        isCurrent: Boolean(meta?.isCurrent),
        hoursByWeeks: entry?.hoursByWeeks ?? [],
        totalHours: entry ? entry.totalHours : null
      }
    })
  }, [sprintsQuery.data, studentSummary])

  const maxWeeks = useMemo(() => {
    return mergedStudentRows.reduce((max, row) => Math.max(max, row.hoursByWeeks.length), 0)
  }, [mergedStudentRows])

  const teamSprintIds = useMemo(() => {
    const orderedIds: string[] = []
    const seen = new Set<string>()

    for (const sprint of sprintsQuery.data ?? []) {
      if (!seen.has(sprint.id)) {
        seen.add(sprint.id)
        orderedIds.push(sprint.id)
      }
    }
    for (const student of summaryQuery.data?.students ?? []) {
      for (const sprint of student.sprints) {
        if (!seen.has(sprint.sprintId)) {
          seen.add(sprint.sprintId)
          orderedIds.push(sprint.sprintId)
        }
      }
    }

    return orderedIds
  }, [sprintsQuery.data, summaryQuery.data])

  const currentSprintIds = useMemo(() => {
    return new Set(
      (sprintsQuery.data ?? []).filter(sprint => sprint.isCurrent).map(sprint => sprint.id)
    )
  }, [sprintsQuery.data])

  const isTableLoading = summaryQuery.isLoading || sprintsQuery.isLoading
  const teamStudents = summaryQuery.data?.students ?? []

  return (
    <Modal isOpened={Boolean(participant)} onClose={onClose}>
      {participant ? (
        <div className={styles.dialog}>
          <div className={styles.header}>
            <div className={styles.identity}>
              <h3 className={styles.title}>
                <Link
                  to={userPath(participant.user.id)}
                  className={styles.userLink}
                  onClick={onClose}
                >
                  {participant.user.meta.name}
                </Link>
              </h3>
              <span className={styles.email}>{participant.user.email}</span>
            </div>
            <CloseButton type='button' aria-label='Закрыть' onClick={onClose} />
          </div>

          {projects.length > 1 ? (
            <div className={styles.projectTabs} role='tablist' aria-label='Проекты участника'>
              {projects.map(project => {
                const isActive = project.projectId === activeProjectId
                return (
                  <button
                    key={`${project.projectId}-${project.roleName}`}
                    type='button'
                    role='tab'
                    aria-selected={isActive}
                    className={`${styles.projectTab} ${isActive ? styles.projectTabActive : ''}`}
                    onClick={() => setSelectedProjectId(project.projectId)}
                  >
                    {project.projectTitle}
                  </button>
                )
              })}
            </div>
          ) : null}

          <div className={styles.kpiStrip}>
            <div className={styles.kpiCell}>
              <span className={styles.kpiLabel}>Проект и роль</span>
              {activeMembership ? (
                <div className={styles.projectMeta}>
                  <Link
                    to={projectPath(activeMembership.projectId)}
                    className={styles.projectLink}
                    onClick={onClose}
                  >
                    {activeMembership.projectTitle}
                  </Link>
                  <span className={styles.metaHint}>
                    {activeMembership.roleName} · {getStatusTranslation(activeMembership.projectStatus)}
                  </span>
                </div>
              ) : (
                <strong className={styles.kpiValue}>—</strong>
              )}
            </div>
            <div className={styles.kpiCell}>
              <span className={styles.kpiLabel}>Общий баланс баллов</span>
              <strong className={`${styles.kpiValue} ${styles.accent}`}>
                {scoresQuery.isLoading
                  ? '...'
                  : scoresQuery.data
                    ? scoresQuery.data.totalScore
                    : '—'}
              </strong>
              <span className={styles.metaHint}>из профиля участника</span>
            </div>
            <div className={styles.kpiCell}>
              <span className={styles.kpiLabel}>Итого по проекту (спринты)</span>
              <strong className={styles.kpiValue}>
                {summaryQuery.isLoading ? '...' : studentSummary ? studentSummary.totalHours : '—'}
              </strong>
              <span className={styles.metaHint}>сумма по ведомости</span>
            </div>
          </div>

          <div className={styles.toolbar}>
            <div className={styles.segmented} role='tablist' aria-label='Режим таблицы'>
              <button
                type='button'
                role='tab'
                aria-selected={viewMode === 'student'}
                className={`${styles.segmentBtn} ${viewMode === 'student' ? styles.segmentBtnActive : ''}`}
                onClick={() => setViewMode('student')}
              >
                Только участник
              </button>
              <button
                type='button'
                role='tab'
                aria-selected={viewMode === 'team'}
                className={`${styles.segmentBtn} ${viewMode === 'team' ? styles.segmentBtnActive : ''}`}
                onClick={() => setViewMode('team')}
              >
                Вся команда проекта{teamStudents.length > 0 ? ` (${teamStudents.length})` : ''}
              </button>
            </div>
          </div>

          <div className={styles.content}>
            {isTableLoading ? (
              <LoadingState variant='section' label='Загрузка таблицы спринтов...' />
            ) : null}

            {!isTableLoading && summaryQuery.isError ? (
              <EmptyState
                tone='error'
                title='Не удалось загрузить ведомость по спринтам'
                hint='Общий баланс баллов выше доступен. Попробуйте открыть позже или проверьте права доступа.'
              />
            ) : null}

            {!isTableLoading && !summaryQuery.isError && viewMode === 'student' ? (
              mergedStudentRows.length === 0 ? (
                <EmptyState
                  title='Данных по спринтам пока нет'
                  hint='Для этого проекта ещё не созданы спринты или не внесены баллы (часы).'
                />
              ) : (
                <>
                  <div className={styles.tableWrap}>
                    <table className={styles.table}>
                      <thead>
                        <tr>
                          <th>Спринт</th>
                          <th>Период</th>
                          {maxWeeks > 0 ? (
                            Array.from({ length: maxWeeks }, (_, idx) => (
                              <th key={idx} className={styles.numCell}>
                                Нед. {idx + 1}
                              </th>
                            ))
                          ) : (
                            <th className={styles.numCell}>По неделям</th>
                          )}
                          <th className={styles.numCell}>Итого за спринт</th>
                        </tr>
                      </thead>
                      <tbody>
                        {mergedStudentRows.map((row, rowIdx) => (
                          <tr key={row.sprintId} className={row.isCurrent ? styles.currentRow : ''}>
                            <td>
                              <div className={styles.sprintTitleBlock} title={row.sprintId}>
                                <div className={styles.sprintCell}>
                                  <span className={styles.sprintName}>Спринт {rowIdx + 1}</span>
                                  {row.isCurrent ? (
                                    <span className={styles.currentBadge}>Текущий</span>
                                  ) : null}
                                </div>
                                <span className={styles.sprintIdSub}>{row.sprintId}</span>
                              </div>
                            </td>
                            <td className={styles.periodCell}>
                              {formatPeriod(row.startDate, row.endDate)}
                            </td>
                            {maxWeeks > 0 ? (
                              Array.from({ length: maxWeeks }, (_, idx) => {
                                const val = row.hoursByWeeks[idx]
                                return (
                                  <td key={idx} className={styles.numCell}>
                                    {val !== undefined ? val : '—'}
                                  </td>
                                )
                              })
                            ) : (
                              <td className={styles.numCell}>—</td>
                            )}
                            <td className={`${styles.numCell} ${styles.boldCell}`}>
                              {row.totalHours !== null ? row.totalHours : '—'}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                      {studentSummary ? (
                        <tfoot>
                          <tr className={styles.totalRow}>
                            <td colSpan={2 + (maxWeeks > 0 ? maxWeeks : 1)}>
                              Итого по проекту
                            </td>
                            <td className={`${styles.numCell} ${styles.boldCell}`}>
                              {studentSummary.totalHours}
                            </td>
                          </tr>
                        </tfoot>
                      ) : null}
                    </table>
                  </div>
                  <p className={styles.caption}>
                    Баллы (часы) по неделям и итоги за спринт загружаются из сводной ведомости
                    проекта (timesheet/summary).
                  </p>
                </>
              )
            ) : null}

            {!isTableLoading && !summaryQuery.isError && viewMode === 'team' ? (
              teamStudents.length === 0 ? (
                <EmptyState
                  title='В ведомости команды пока нет записей'
                  hint='Оценки или часы участников этого проекта ещё не переданы.'
                />
              ) : (
                <div className={styles.tableWrap}>
                  <table className={styles.table}>
                    <thead>
                      <tr>
                        <th>Участник</th>
                        {teamSprintIds.map((sprintId, sprintIdx) => (
                          <th key={sprintId} className={styles.numCell} title={sprintId}>
                            <div className={styles.sprintHeader}>
                              <div className={styles.sprintHeaderTop}>
                                <span className={styles.sprintName}>Спринт {sprintIdx + 1}</span>
                                {currentSprintIds.has(sprintId) ? (
                                  <span className={styles.currentBadge}>Текущий</span>
                                ) : null}
                              </div>
                              <span className={styles.sprintIdSub}>{sprintId}</span>
                            </div>
                          </th>
                        ))}
                        <th className={styles.numCell}>Итого</th>
                      </tr>
                    </thead>
                    <tbody>
                      {teamStudents.map(student => {
                        const isSelected = student.studentId === participant.user.id
                        const bySprint = new Map(
                          student.sprints.map(sprint => [sprint.sprintId, sprint.totalHours])
                        )

                        return (
                          <tr
                            key={student.studentId}
                            className={isSelected ? styles.highlightRow : ''}
                          >
                            <td>
                              <Link
                                to={userPath(student.studentId)}
                                className={styles.memberLink}
                                onClick={onClose}
                              >
                                {student.studentName}
                              </Link>
                            </td>
                            {teamSprintIds.map(sprintId => {
                              const value = bySprint.get(sprintId)
                              return (
                                <td key={sprintId} className={styles.numCell}>
                                  {value !== undefined ? value : '—'}
                                </td>
                              )
                            })}
                            <td className={`${styles.numCell} ${styles.boldCell}`}>
                              {student.totalHours}
                            </td>
                          </tr>
                        )
                      })}
                    </tbody>
                  </table>
                </div>
              )
            ) : null}
          </div>
        </div>
      ) : null}
    </Modal>
  )
}
