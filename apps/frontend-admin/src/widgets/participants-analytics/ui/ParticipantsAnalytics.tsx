import { useMemo, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import styles from './ParticipantsAnalytics.module.css'
import { SprintScoresModal } from './SprintScoresModal'
import {
  buildParticipantsReport,
  exportParticipantsCsv,
  type ParticipantRow,
  type ParticipantStatus
} from '../lib/buildParticipantsReport'
import { getStatusTranslation, useAllProjectsSnapshot } from '@/entities/project'
import { getHighestRole, ROLES_TRANSLATIONS, useAllUsersSnapshot } from '@/entities/user'
import {
  Card,
  EmptyState,
  LoadingState,
  Pagination,
  projectPath,
  SearchInput,
  userPath
} from '@/shared'

type StatusFilter = 'all' | ParticipantStatus

const PAGE_SIZE = 25

export function ParticipantsAnalytics() {
  const usersQuery = useAllUsersSnapshot(true)
  const projectsQuery = useAllProjectsSnapshot(true)

  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all')
  const [studentsOnly, setStudentsOnly] = useState(true)
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [selectedParticipant, setSelectedParticipant] = useState<ParticipantRow | null>(null)
  const tableWrapRef = useRef<HTMLDivElement>(null)

  const isLoading = usersQuery.isLoading || projectsQuery.isLoading
  const isError = usersQuery.isError || projectsQuery.isError
  const isTruncated = Boolean(
    usersQuery.data?.isTruncated || projectsQuery.data?.isTruncated
  )

  const allRows = useMemo(() => {
    const users = usersQuery.data?.users ?? []
    const projects = projectsQuery.data?.projects ?? []
    return buildParticipantsReport(users, projects)
  }, [usersQuery.data?.users, projectsQuery.data?.projects])

  const audienceRows = useMemo(() => {
    return studentsOnly ? allRows.filter(row => row.isStudent) : allRows
  }, [allRows, studentsOnly])

  const counts = useMemo(() => {
    let inTeam = 0
    let withoutProject = 0
    for (const row of audienceRows) {
      if (row.status === 'in_team') inTeam += 1
      else withoutProject += 1
    }
    const total = audienceRows.length
    const inTeamPct = total > 0 ? Math.round((inTeam / total) * 100) : 0
    const withoutProjectPct = total > 0 ? Math.round((withoutProject / total) * 100) : 0
    return { total, inTeam, withoutProject, inTeamPct, withoutProjectPct }
  }, [audienceRows])

  const filteredRows = useMemo(() => {
    const query = search.trim().toLowerCase()

    return audienceRows.filter(row => {
      if (statusFilter !== 'all' && row.status !== statusFilter) return false
      if (!query) return true

      if (row.user.meta.name.toLowerCase().includes(query)) return true
      if (row.user.email.toLowerCase().includes(query)) return true
      if (row.user.id.toLowerCase().includes(query)) return true
      return row.projects.some(
        project =>
          project.projectTitle.toLowerCase().includes(query) ||
          project.roleName.toLowerCase().includes(query)
      )
    })
  }, [audienceRows, statusFilter, search])

  const totalPages = Math.max(1, Math.ceil(filteredRows.length / PAGE_SIZE))
  const safePage = Math.min(page, totalPages)
  const paginatedRows = useMemo(() => {
    const start = (safePage - 1) * PAGE_SIZE
    return filteredRows.slice(start, start + PAGE_SIZE)
  }, [filteredRows, safePage])

  const barTotal = Math.max(1, counts.total)

  const handleStatusChange = (next: StatusFilter) => {
    setStatusFilter(next)
    setPage(1)
    tableWrapRef.current?.scrollTo({ top: 0 })
  }

  const handleAudienceChange = (onlyStudents: boolean) => {
    setStudentsOnly(onlyStudents)
    setPage(1)
    tableWrapRef.current?.scrollTo({ top: 0 })
  }

  const handleSearchChange = (value: string) => {
    setSearch(value)
    setPage(1)
    tableWrapRef.current?.scrollTo({ top: 0 })
  }

  const handlePageSelect = (nextPage: number) => {
    setPage(nextPage)
    tableWrapRef.current?.scrollTo({ top: 0 })
  }

  return (
    <div className={styles.wrapper}>
      {isTruncated ? (
        <div className={styles.warningBanner} role='status'>
          Показана неполная выборка: загружено {usersQuery.data?.users.length ?? 0} из{' '}
          {usersQuery.data?.total ?? 0} пользователей и {projectsQuery.data?.projects.length ?? 0}{' '}
          из {projectsQuery.data?.total ?? 0} проектов.
        </div>
      ) : null}

      <Card title='Распределение участников' className={`${styles.card} ${styles.summaryCard}`}>
        {isLoading ? <LoadingState variant='section' label='Подсчёт участников...' /> : null}
        {isError ? <p className={styles.error}>Не удалось загрузить данные участников</p> : null}
        {!isLoading && !isError ? (
          <>
            <div className={styles.distributionBar} aria-label='Доля участников в команде и без проекта'>
              <div
                className={styles.segGood}
                style={{ width: `${(counts.inTeam / barTotal) * 100}%` }}
                title={`В команде: ${counts.inTeam}`}
              />
              <div
                className={styles.segBad}
                style={{ width: `${(counts.withoutProject / barTotal) * 100}%` }}
                title={`Без проекта: ${counts.withoutProject}`}
              />
            </div>

            <div className={styles.kpiStrip}>
              <button
                type='button'
                className={`${styles.kpiCell} ${statusFilter === 'all' ? styles.kpiActive : ''}`}
                onClick={() => handleStatusChange('all')}
              >
                <span className={styles.kpiLabel}>Всего</span>
                <strong>{counts.total}</strong>
                <span className={styles.kpiHint}>
                  {studentsOnly ? 'студентов' : 'пользователей'}
                </span>
              </button>

              <button
                type='button'
                className={`${styles.kpiCell} ${statusFilter === 'without_project' ? styles.kpiActive : ''}`}
                onClick={() => handleStatusChange('without_project')}
              >
                <span className={styles.kpiLabel}>Без проекта</span>
                <strong className={styles.bad}>{counts.withoutProject}</strong>
                <span className={styles.kpiHint}>{counts.withoutProjectPct}% от выборки</span>
              </button>

              <button
                type='button'
                className={`${styles.kpiCell} ${statusFilter === 'in_team' ? styles.kpiActive : ''}`}
                onClick={() => handleStatusChange('in_team')}
              >
                <span className={styles.kpiLabel}>В команде</span>
                <strong className={styles.good}>{counts.inTeam}</strong>
                <span className={styles.kpiHint}>{counts.inTeamPct}% в активных проектах</span>
              </button>
            </div>
          </>
        ) : null}
      </Card>

      <Card title='Список участников' className={`${styles.card} ${styles.listCard}`}>
        <div className={styles.toolbar}>
          <div className={styles.filtersGroup}>
            <div className={styles.segmented} role='tablist' aria-label='Фильтр по статусу участия'>
              <button
                type='button'
                role='tab'
                aria-selected={statusFilter === 'all'}
                className={`${styles.segmentBtn} ${statusFilter === 'all' ? styles.segmentBtnActive : ''}`}
                onClick={() => handleStatusChange('all')}
              >
                Все ({counts.total})
              </button>
              <button
                type='button'
                role='tab'
                aria-selected={statusFilter === 'without_project'}
                className={`${styles.segmentBtn} ${statusFilter === 'without_project' ? styles.segmentBtnActive : ''}`}
                onClick={() => handleStatusChange('without_project')}
              >
                Без проекта ({counts.withoutProject})
              </button>
              <button
                type='button'
                role='tab'
                aria-selected={statusFilter === 'in_team'}
                className={`${styles.segmentBtn} ${statusFilter === 'in_team' ? styles.segmentBtnActive : ''}`}
                onClick={() => handleStatusChange('in_team')}
              >
                В команде ({counts.inTeam})
              </button>
            </div>

            <div className={styles.segmented} role='tablist' aria-label='Фильтр по аудитории'>
              <button
                type='button'
                role='tab'
                aria-selected={studentsOnly}
                className={`${styles.segmentBtn} ${studentsOnly ? styles.segmentBtnActive : ''}`}
                onClick={() => handleAudienceChange(true)}
              >
                Только студенты
              </button>
              <button
                type='button'
                role='tab'
                aria-selected={!studentsOnly}
                className={`${styles.segmentBtn} ${!studentsOnly ? styles.segmentBtnActive : ''}`}
                onClick={() => handleAudienceChange(false)}
              >
                Все пользователи
              </button>
            </div>
          </div>

          <div className={styles.actionsGroup}>
            <SearchInput
              className={styles.searchInput}
              value={search}
              onChange={e => handleSearchChange(e.target.value)}
              onClear={() => handleSearchChange('')}
              placeholder='Поиск по ФИО, email, ID или проекту...'
            />
            <button
              type='button'
              className={styles.exportBtn}
              disabled={filteredRows.length === 0 || isLoading}
              onClick={() => exportParticipantsCsv(filteredRows)}
            >
              Экспорт CSV
            </button>
          </div>
        </div>

        {isLoading ? <LoadingState variant='section' label='Загрузка списка...' /> : null}
        {isError ? <p className={styles.error}>Не удалось загрузить список участников</p> : null}

        {!isLoading && !isError ? (
          filteredRows.length === 0 ? (
            <EmptyState
              title='Участники не найдены'
              hint='Измените фильтр статуса, аудитории или поисковый запрос'
            />
          ) : (
            <>
              <div ref={tableWrapRef} className={styles.tableWrap}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Участник</th>
                      <th>Email</th>
                      <th>Статус</th>
                      <th>Проект и роль</th>
                      <th>Спринты и баллы</th>
                    </tr>
                  </thead>
                  <tbody>
                    {paginatedRows.map(row => (
                      <tr key={row.user.id} className={styles.tableRow}>
                        <td>
                          <div className={styles.userCell}>
                            <Link className={styles.userLink} to={userPath(row.user.id)}>
                              {row.user.meta.name}
                            </Link>
                            <span className={styles.userMeta}>
                              {ROLES_TRANSLATIONS[getHighestRole(row.user.roles).type]}
                            </span>
                          </div>
                        </td>
                        <td>
                          <a className={styles.emailLink} href={`mailto:${row.user.email}`}>
                            {row.user.email}
                          </a>
                        </td>
                        <td>
                          <span
                            className={`${styles.statusTag} ${
                              row.status === 'in_team' ? styles.goodTag : styles.badTag
                            }`}
                          >
                            {row.status === 'in_team' ? 'В команде' : 'Без проекта'}
                          </span>
                        </td>
                        <td>
                          {row.projects.length === 0 ? (
                            <span className={styles.muted}>—</span>
                          ) : (
                            <div className={styles.projectsList}>
                              {row.projects.map(project => (
                                <div
                                  key={`${project.projectId}-${project.roleName}`}
                                  className={styles.projectItem}
                                >
                                  <Link
                                    className={styles.projectLink}
                                    to={projectPath(project.projectId)}
                                  >
                                    {project.projectTitle}
                                  </Link>
                                  <span className={styles.roleBadge}>{project.roleName}</span>
                                  <span className={styles.projectStatus}>
                                    {getStatusTranslation(project.projectStatus)}
                                  </span>
                                </div>
                              ))}
                            </div>
                          )}
                        </td>
                        <td className={styles.actionsCell}>
                          {row.status === 'in_team' ? (
                            <button
                              type='button'
                              className={styles.sprintsBtn}
                              onClick={() => setSelectedParticipant(row)}
                            >
                              Таблица спринтов
                            </button>
                          ) : (
                            <span className={styles.muted}>—</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {totalPages > 1 ? (
                <div className={styles.paginationWrap}>
                  <Pagination
                    currentPage={safePage}
                    totalPages={totalPages}
                    onPageSelect={handlePageSelect}
                  />
                </div>
              ) : null}
            </>
          )
        ) : null}
      </Card>

      <SprintScoresModal
        participant={selectedParticipant}
        onClose={() => setSelectedParticipant(null)}
      />
    </div>
  )
}
