import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import styles from './UserProjectsList.module.css'
import { ProjectSlot, useUserProjects } from '@/entities/project'
import {
  EmptyState,
  LoadingState,
  Pagination,
  projectPath,
  SearchInput,
  useDebounce
} from '@/shared'

interface UserProjectsListProps {
  userId: string
}

export function UserProjectsList({ userId }: UserProjectsListProps) {
  const navigate = useNavigate()
  const [localQuery, setLocalQuery] = useState('')
  const [page, setPage] = useState(1)
  const limit = 10
  const query = useDebounce(localQuery, 300)

  const { data, isSuccess, isLoading, isError, refetch } = useUserProjects(userId, {
    query: query.toLowerCase(),
    offset: (page - 1) * limit,
    limit
  })
  const { projects, total } = data || { projects: [], total: 0 }

  const totalPages = Math.ceil(total / limit) || 1

  return (
    <div className={styles.container}>
      <p className={styles.title}>Проекты пользователя</p>
      <p className={styles.hint}>Созданные и проекты, где пользователь в команде</p>
      <div className={styles.projectSearch}>
        <SearchInput
          value={localQuery}
          onChange={e => {
            setLocalQuery(e.target.value)
            setPage(1)
          }}
          onClear={() => {
            setLocalQuery('')
            setPage(1)
          }}
          placeholder={'Найти проект...'}
        />
        <div className={styles.list}>
          {isLoading && <LoadingState variant='inline' label='Загружаем проекты...' />}
          {isError && (
            <div className={styles.errorBox}>
              <EmptyState
                tone='error'
                title='Не удалось загрузить проекты'
                hint='Обновите страницу или попробуйте позже'
              />
              <button
                type='button'
                className={styles.retryBtn}
                onClick={() => {
                  void refetch()
                }}
              >
                Повторить
              </button>
            </div>
          )}
          {isSuccess && projects.length === 0 ? (
            <EmptyState
              title={query ? 'Ничего не нашлось' : 'Проектов пока нет'}
              hint={
                query
                  ? 'Попробуйте изменить запрос'
                  : 'Пользователь ещё не создал проект и не состоит в команде'
              }
            />
          ) : (
            projects.map(project => (
              <ProjectSlot
                key={project.id}
                project={project}
                isClickable
                onClick={() => {
                  void navigate(projectPath(project.id))
                }}
              />
            ))
          )}
        </div>
        {totalPages > 1 && (
          <Pagination currentPage={page} totalPages={totalPages} onPageSelect={setPage} />
        )}
      </div>
    </div>
  )
}
