import { useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import styles from './ReportsPage.module.css'
import { ParticipantsAnalytics } from '@/widgets/participants-analytics'
import {
  getProjectTeamStats,
  getStatusTranslation,
  useProjectsReportSnapshot,
  type ProjectStatus,
  type TeamReadiness
} from '@/entities/project'
import { Card, LoadingState, Pagination, projectPath, ROUTES } from '@/shared'

type ReportsTab = 'projects' | 'participants'

const PROJECTS_PAGE_SIZE = 10

const FUNNEL_STATUSES: ProjectStatus[] = ['pending', 'recruiting', 'inprogress', 'completed']
const SIDE_STATUSES: ProjectStatus[] = ['needsrework', 'recruitmentcompleted', 'rejected', 'notimplemented']

const SIDE_TONE: Partial<Record<ProjectStatus, string>> = {
  needsrework: styles.toneWarn,
  recruitmentcompleted: styles.toneMuted,
  rejected: styles.toneBad,
  notimplemented: styles.toneBad
}

const READINESS_ORDER: TeamReadiness[] = ['empty', 'not_ready', 'core_only', 'complete']

const READINESS_CLASS: Record<TeamReadiness, string> = {
  empty: styles.emptyTag,
  not_ready: styles.badTag,
  core_only: styles.warnTag,
  complete: styles.goodTag
}

export const ReportsPage = () => {
  const [searchParams, setSearchParams] = useSearchParams()
  const rawTab = searchParams.get('tab')
  const activeTab: ReportsTab = rawTab === 'participants' ? 'participants' : 'projects'
  const [projectsPage, setProjectsPage] = useState(1)
  const tableWrapRef = useRef<HTMLDivElement>(null)

  const setActiveTab = (tab: ReportsTab) => {
    const next = new URLSearchParams(searchParams)
    if (tab === 'projects') {
      next.delete('tab')
    } else {
      next.set('tab', tab)
    }
    setSearchParams(next, { replace: true })
  }

  const snapshot = useProjectsReportSnapshot(100, activeTab === 'projects')
  const projects = snapshot.data?.projects ?? []
  const totalKnown = snapshot.data?.total ?? projects.length

  const statusCounts: Record<string, number> = {}
  for (const s of [...FUNNEL_STATUSES, ...SIDE_STATUSES]) statusCounts[s] = 0
  for (const p of projects) {
    if (p.status in statusCounts) statusCounts[p.status] += 1
  }

  const readinessCounts: Record<TeamReadiness, number> = {
    empty: 0,
    not_ready: 0,
    core_only: 0,
    complete: 0
  }

  const rows = projects.map(project => {
    const stats = getProjectTeamStats(project)
    readinessCounts[stats.readiness] += 1
    return { project, stats }
  })

  const funnelIndex = (status: string) => {
    const i = FUNNEL_STATUSES.indexOf(status as ProjectStatus)
    return i === -1 ? FUNNEL_STATUSES.length + SIDE_STATUSES.indexOf(status as ProjectStatus) : i
  }

  rows.sort((a, b) => {
    const r =
      READINESS_ORDER.indexOf(a.stats.readiness) - READINESS_ORDER.indexOf(b.stats.readiness)
    if (r !== 0) return r
    return funnelIndex(a.project.status) - funnelIndex(b.project.status)
  })

  const totalProjectsCount = projects.length
  const totalProjectsForBar = Math.max(1, totalProjectsCount)

  const totalProjectsPages = Math.max(1, Math.ceil(rows.length / PROJECTS_PAGE_SIZE))
  const safeProjectsPage = Math.min(projectsPage, totalProjectsPages)
  const paginatedRows = rows.slice(
    (safeProjectsPage - 1) * PROJECTS_PAGE_SIZE,
    safeProjectsPage * PROJECTS_PAGE_SIZE
  )

  const handleProjectsPageSelect = (nextPage: number) => {
    setProjectsPage(nextPage)
    tableWrapRef.current?.scrollTo({ top: 0 })
  }

  return (
    <main className={styles.main}>
      <div className={styles.pageHeader}>
        <div>
          <h2>Отчёты</h2>
          <p className={styles.lead}>
            {activeTab === 'participants'
              ? 'Занятость студентов в активных проектах и сводка по спринтам'
              : `Статусы жизненного цикла и укомплектованность команд по ${projects.length}${totalKnown > projects.length ? ` из ${totalKnown}` : ''} проектам`}
          </p>
        </div>
        <div className={styles.headerControls}>
          <div className={styles.tabSwitch} role='tablist' aria-label='Раздел аналитики'>
            <button
              type='button'
              role='tab'
              aria-selected={activeTab === 'projects'}
              className={`${styles.tabBtn} ${activeTab === 'projects' ? styles.tabBtnActive : ''}`}
              onClick={() => setActiveTab('projects')}
            >
              Проекты
            </button>
            <button
              type='button'
              role='tab'
              aria-selected={activeTab === 'participants'}
              className={`${styles.tabBtn} ${activeTab === 'participants' ? styles.tabBtnActive : ''}`}
              onClick={() => setActiveTab('participants')}
            >
              Участники
            </button>
          </div>
          <Link
            to={activeTab === 'participants' ? ROUTES.USERS : ROUTES.PROJECTS}
            className={styles.headerAction}
          >
            {activeTab === 'participants' ? 'Каталог пользователей' : 'Каталог проектов'}
          </Link>
        </div>
      </div>

      {activeTab === 'participants' ? (
        <ParticipantsAnalytics />
      ) : (
        <>
          <div className={styles.topGrid}>
        <Card title='Воронка жизненного цикла' className={styles.card}>
          {snapshot.isLoading ? <LoadingState variant='section' label='Загрузка отчёта...' /> : null}
          {snapshot.isError ? <p className={styles.error}>Не удалось загрузить данные</p> : null}
          {snapshot.data ? (
            <>
              <div className={styles.pipeline}>
                <Link
                  to={ROUTES.PROJECTS}
                  className={`${styles.pipelineRow} ${styles.pipelineAllRow}`}
                >
                  <div className={styles.pipelineTop}>
                    <span className={styles.pipelineLabel}>Все</span>
                    <span className={styles.pipelineRight}>
                      <strong className={styles.pipelineCount}>{totalProjectsCount}</strong>
                      <span className={styles.pipelinePct}>
                        {totalProjectsCount > 0 ? '100%' : '0%'}
                      </span>
                    </span>
                  </div>
                  <div className={styles.pipelineTrack}>
                    <div
                      className={`${styles.pipelineFill} ${styles.pipelineFillAll}`}
                      style={{ width: totalProjectsCount > 0 ? '100%' : '0%' }}
                    />
                  </div>
                </Link>

                {FUNNEL_STATUSES.map(status => {
                  const count = statusCounts[status] ?? 0
                  const share =
                    totalProjectsCount > 0 ? Math.round((count / totalProjectsCount) * 100) : 0
                  const barWidth =
                    count === 0 ? 0 : Math.max(4, Math.round((count / totalProjectsForBar) * 100))

                  return (
                    <Link
                      key={status}
                      to={`${ROUTES.PROJECTS}?status=${status}`}
                      className={styles.pipelineRow}
                    >
                      <div className={styles.pipelineTop}>
                        <span className={styles.pipelineLabel}>{getStatusTranslation(status)}</span>
                        <span className={styles.pipelineRight}>
                          <strong className={styles.pipelineCount}>{count}</strong>
                          <span className={styles.pipelinePct}>{share}%</span>
                        </span>
                      </div>
                      <div className={styles.pipelineTrack}>
                        <div className={styles.pipelineFill} style={{ width: `${barWidth}%` }} />
                      </div>
                    </Link>
                  )
                })}
              </div>

              <div className={styles.sideSection}>
                <span className={styles.sideTitle}>Вне основной воронки</span>
                <div className={styles.sideRow}>
                  {SIDE_STATUSES.map(status => (
                    <Link
                      key={status}
                      className={`${styles.sideChip} ${SIDE_TONE[status] ?? ''}`}
                      to={`${ROUTES.PROJECTS}?status=${status}`}
                    >
                      <span>{getStatusTranslation(status)}</span>
                      <strong>{statusCounts[status] ?? 0}</strong>
                    </Link>
                  ))}
                </div>
              </div>
            </>
          ) : null}
        </Card>

        <Card title='Укомплектованность команд' className={styles.card}>
          {snapshot.isLoading ? <LoadingState variant='section' label='Подсчёт команд...' /> : null}
          {snapshot.data ? (
            <>
              <div className={styles.distributionBar} aria-label='Распределение готовности команд'>
                <div
                  className={styles.segGood}
                  style={{ width: `${(readinessCounts.complete / totalProjectsForBar) * 100}%` }}
                  title={`Собраны: ${readinessCounts.complete}`}
                />
                <div
                  className={styles.segWarn}
                  style={{ width: `${(readinessCounts.core_only / totalProjectsForBar) * 100}%` }}
                  title={`Основные роли: ${readinessCounts.core_only}`}
                />
                <div
                  className={styles.segBad}
                  style={{ width: `${(readinessCounts.not_ready / totalProjectsForBar) * 100}%` }}
                  title={`Не готовы: ${readinessCounts.not_ready}`}
                />
                <div
                  className={styles.segEmpty}
                  style={{ width: `${(readinessCounts.empty / totalProjectsForBar) * 100}%` }}
                  title={`Нет участников: ${readinessCounts.empty}`}
                />
              </div>

              <div className={styles.readinessList}>
                {[
                  {
                    key: 'empty',
                    label: 'Нет участников',
                    hint: '0 занятых мест',
                    count: readinessCounts.empty,
                    dotClass: styles.dotEmpty,
                    valueClass: styles.muted
                  },
                  {
                    key: 'not_ready',
                    label: 'Не готовы',
                    hint: 'мин. места не закрыты',
                    count: readinessCounts.not_ready,
                    dotClass: styles.dotBad,
                    valueClass: styles.bad
                  },
                  {
                    key: 'core_only',
                    label: 'Основные роли',
                    hint: 'есть свободные места',
                    count: readinessCounts.core_only,
                    dotClass: styles.dotWarn,
                    valueClass: styles.warn
                  },
                  {
                    key: 'complete',
                    label: 'Собраны',
                    hint: 'все места заняты',
                    count: readinessCounts.complete,
                    dotClass: styles.dotGood,
                    valueClass: styles.good
                  }
                ].map(item => {
                  const pct =
                    totalProjectsCount > 0 ? Math.round((item.count / totalProjectsCount) * 100) : 0
                  return (
                    <div key={item.key} className={styles.readinessRow}>
                      <div className={styles.readinessLeft}>
                        <span className={`${styles.readinessDot} ${item.dotClass}`} aria-hidden />
                        <div className={styles.readinessText}>
                          <span className={styles.readinessLabel}>{item.label}</span>
                          <span className={styles.readinessHint}>{item.hint}</span>
                        </div>
                      </div>
                      <div className={styles.readinessRight}>
                        <strong className={item.valueClass}>{item.count}</strong>
                        <span className={styles.readinessPct}>{pct}%</span>
                      </div>
                    </div>
                  )
                })}
              </div>
            </>
          ) : null}
        </Card>
      </div>

      <Card title='Детализация проектов' className={`${styles.card} ${styles.listCard}`}>
        {snapshot.isLoading ? <LoadingState variant='section' label='Загрузка списка...' /> : null}
        {snapshot.isError ? <p className={styles.error}>Не удалось загрузить данные</p> : null}
        {snapshot.data ? (
          <>
            <div ref={tableWrapRef} className={styles.tableWrap}>
              <table className={styles.table}>
                <thead>
                  <tr>
                    <th>Проект</th>
                    <th>Статус</th>
                    <th>Готовность</th>
                    <th>Укомплектованность</th>
                    <th>Роли</th>
                    <th>Заявки</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.length === 0 ? (
                    <tr>
                      <td colSpan={6} className={styles.empty}>
                        Нет проектов
                      </td>
                    </tr>
                  ) : (
                    paginatedRows.map(({ project, stats }) => (
                      <tr key={project.id} className={styles.tableRow}>
                        <td>
                          <Link className={styles.projectLink} to={projectPath(project.id)}>
                            {project.meta.title}
                          </Link>
                        </td>
                        <td>
                          <span className={styles.statusTag}>{getStatusTranslation(project.status)}</span>
                        </td>
                        <td>
                          <span className={`${styles.readinessTag} ${READINESS_CLASS[stats.readiness]}`}>
                            {stats.readinessLabel}
                          </span>
                        </td>
                        <td className={styles.num}>
                          {stats.filled}/{stats.places}
                          {stats.minRequired > 0 ? (
                            <span className={styles.muted}> (мин. {stats.minRequired})</span>
                          ) : null}
                        </td>
                        <td className={styles.roles} title={stats.rolesDetail}>
                          {stats.rolesLabel}
                        </td>
                        <td className={styles.num}>{stats.applications}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
            {totalProjectsPages > 1 ? (
              <div className={styles.paginationWrap}>
                <Pagination
                  currentPage={safeProjectsPage}
                  totalPages={totalProjectsPages}
                  onPageSelect={handleProjectsPageSelect}
                />
              </div>
            ) : null}
          </>
        ) : null}
      </Card>
        </>
      )}
    </main>
  )
}
