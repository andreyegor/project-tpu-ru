import clsx from 'clsx'
import { useEffect, useMemo, useState } from 'react'
import { useSearchParams, useLocation } from 'react-router-dom'
import styles from './ProjectModerationPage.module.css'
import { ProjectModeration } from '@/widgets/project-moderation'
import {
  NoProjectsFallback,
  ProjectCardVertical,
  ProjectModerationStatus,
  useProjectDetails,
  useProjects,
  type ProjectCardData,
} from '@/entities/project'
import { Pagination } from '@/shared/ui/Pagination'
import { ProjectSkeleton, TextSkeleton } from '@/shared/ui/skeleton'

const MODERATION_PAGE_SIZE = 20

export function ProjectModerationPage() {
  const [page, setPage] = useState(1)
  const { data, isLoading, isError } = useProjects({
    status: ['Pending'],
    sort: 'created_desc',
    limit: MODERATION_PAGE_SIZE,
    offset: (page - 1) * MODERATION_PAGE_SIZE,
  })
  const pageProjects = data?.projects ?? []
  const total = data?.total ?? 0
  const totalPages = Math.max(1, Math.ceil(total / MODERATION_PAGE_SIZE))

  useEffect(() => {
    if (total > 0 && (page - 1) * MODERATION_PAGE_SIZE >= total) {
      setPage(totalPages)
    }
  }, [page, total, totalPages])

  const [searchParams] = useSearchParams()
  const location = useLocation()
  const queryProjectId = searchParams.get('projectId') || (location.state as { projectId?: string } | null)?.projectId
  const [selectedProjectId, setSelectedProjectId] = useState<string | null>(queryProjectId || null)

  const shouldFetchDirectProject = Boolean(
    queryProjectId && !pageProjects.some(p => p.id === queryProjectId)
  )
  const { data: directProject } = useProjectDetails(
    shouldFetchDirectProject ? queryProjectId! : ''
  )

  const projects = useMemo(() => {
    if (directProject && directProject.status === 'Pending' && !pageProjects.some(p => p.id === directProject.id)) {
      return [directProject, ...pageProjects]
    }
    return pageProjects
  }, [directProject, pageProjects])

  useEffect(() => {
    const targetId = searchParams.get('projectId') || (location.state as { projectId?: string } | null)?.projectId
    if (targetId) {
      setSelectedProjectId(targetId)
    }
  }, [searchParams, location.state])

  const canProjectBeChosen = (project: ProjectCardData) => project.status === 'Pending'
  const hasPendingProjects = projects.some(canProjectBeChosen)

  const selectedProject = selectedProjectId ? projects.find(p => p.id === selectedProjectId) : null
  const activeProject =
    (selectedProject && canProjectBeChosen(selectedProject) ? selectedProject : null) ??
    projects.find(canProjectBeChosen) ??
    null

  const activeProjectId = activeProject?.id ?? null

  const handleSelectProject = (projectId: string) => {
    const project = projects.find(p => p.id === projectId)
    if (project && canProjectBeChosen(project)) {
      setSelectedProjectId(projectId)
    }
  }

  return (
    <>
      <aside className={styles.side}>
        {isLoading
          ? Array.from({ length: 4 }, (_, i) => <ProjectSkeleton className={styles.skeleton} key={i} />)
          : projects.map(project => (
              <ProjectCardVertical
                key={project.id}
                className={clsx(
                  styles.project,
                  canProjectBeChosen(project) && styles.pointer,
                  project.id === activeProjectId && styles.active
                )}
                project={project}
                onClick={() => handleSelectProject(project.id)}
                small
                headerSlot={<ProjectModerationStatus status={project.status} className={styles.status} />}
              />
            ))}
        {totalPages > 1 && (
          <div className={styles.pagination}>
            <Pagination currentPage={page} onPageSelect={setPage} totalPages={totalPages} />
          </div>
        )}
      </aside>
      <div className={styles.content}>
        {isLoading ? (
          <div className={styles.skeleton} aria-busy="true">
            <TextSkeleton />
            <TextSkeleton />
            <ProjectSkeleton className={styles.project} />
            <TextSkeleton />
            <ProjectSkeleton className={styles.project} />
          </div>
        ) : isError ? (
          <div className={styles.skeleton}>
            <p>Не удалось загрузить проекты на модерацию</p>
          </div>
        ) : activeProject ? (
          <ProjectModeration project={activeProject} />
        ) : (
          <NoProjectsFallback
            title={hasPendingProjects ? 'Активного проекта пока нет' : 'Нет проектов на модерации'}
            description={hasPendingProjects ? 'Выберите проект, чтобы начать рассмотрение' : 'Все отправленные проекты уже проверены'}
          />
        )}
      </div>
    </>
  )
}
