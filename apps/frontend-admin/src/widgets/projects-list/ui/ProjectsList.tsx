import { useLocation, useNavigate } from 'react-router-dom'
import styles from './ProjectsList.module.css'
import {
  ALL_PROJECT_STATUSES,
  getStatusTranslation,
  getTypeTranslation,
  ProjectSlot,
  useProjectsByName,
  type ProjectStatus,
  type ProjectType
} from '@/entities/project'
import { USER_CAPABILITIES, hasCapability, useMe } from '@/entities/user'
import {
  EmptyState,
  LoadingState,
  Pagination,
  projectPath,
  ScrollableList,
  SearchInput,
  useQueryFilters,
  useQuerySync
} from '@/shared'

const PROJECT_TYPES: ProjectType[] = ['Study', 'Case', 'Real']
const PUBLIC_PROJECT_STATUSES: ProjectStatus[] = [
  'recruiting',
  'recruitmentcompleted',
  'inprogress',
  'completed'
]

const ProjectsList = () => {
  const navigate = useNavigate()
  const location = useLocation()
  const { data: me } = useMe()
  const canSearchAny = hasCapability(me, USER_CAPABILITIES.CanSearchAnyProjects)

  const {
    page,
    setPage,
    limit,
    offset,
    query,
    setQuery,
    status,
    setStatus,
    projectType,
    setProjectType
  } = useQueryFilters()
  const [localQuery, setLocalQuery] = useQuerySync(query, setQuery)

  const availableStatuses = canSearchAny ? ALL_PROJECT_STATUSES : PUBLIC_PROJECT_STATUSES
  const effectiveStatus =
    status && (canSearchAny || PUBLIC_PROJECT_STATUSES.includes(status as ProjectStatus))
      ? status
      : undefined

  const { data, isSuccess, isLoading, isError } = useProjectsByName({
    query: query.toLowerCase(),
    offset,
    limit,
    status: effectiveStatus,
    projectType: projectType || undefined
  })
  const { projects, total } = data || { projects: [], total: 0 }

  const totalPages = Math.ceil(total / limit) || 1
  const currentListUrl = `${location.pathname}${location.search}`

  return (
    <div className={styles.container}>
      <SearchInput
        value={localQuery}
        onChange={e => setLocalQuery(e.target.value)}
        onClear={() => setLocalQuery('')}
        placeholder={'Найти проект...'}
      />
      <div className={styles.filters}>
        <select
          className={styles.select}
          value={effectiveStatus ?? ''}
          onChange={e => setStatus(e.target.value)}
          aria-label='Фильтр по статусу'
        >
          <option value=''>Все статусы</option>
          {availableStatuses.map(s => (
            <option key={s} value={s}>
              {getStatusTranslation(s)}
            </option>
          ))}
        </select>
        <select
          className={styles.select}
          value={projectType}
          onChange={e => setProjectType(e.target.value)}
          aria-label='Фильтр по типу'
        >
          <option value=''>Все типы</option>
          {PROJECT_TYPES.map(t => (
            <option key={t} value={t}>
              {getTypeTranslation(t)}
            </option>
          ))}
        </select>
      </div>
      <ScrollableList>
        {isLoading && <LoadingState variant='section' label='Загружаем проекты...' />}
        {isError && (
          <EmptyState
            tone='error'
            title='Не удалось загрузить проекты'
            hint='Обновите страницу или попробуйте позже'
          />
        )}
        {isSuccess && projects.length === 0 ? (
          <EmptyState title='Проекты не найдены' hint='Измените запрос или сбросьте фильтры' />
        ) : (
          projects.map(project => (
            <ProjectSlot
              key={project.id}
              project={project}
              isClickable
              onClick={() => {
                void navigate(projectPath(project.id), {
                  state: { from: currentListUrl }
                })
              }}
            />
          ))
        )}
      </ScrollableList>
      {totalPages !== 1 && (
        <Pagination currentPage={page} totalPages={totalPages} onPageSelect={setPage} />
      )}
    </div>
  )
}

export default ProjectsList
