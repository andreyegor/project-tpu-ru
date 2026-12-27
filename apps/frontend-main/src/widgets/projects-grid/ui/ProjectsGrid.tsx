import clsx from 'clsx'
import { useEffect, type ReactElement } from 'react'
import { useNavigate } from 'react-router-dom'
import styles from './ProjectsGrid.module.css'
import { useFilterStore } from '@/features/filter'
import { LikeProjectButton } from '@/features/like-project'
import {
  NoRecruitingBlock,
  ProjectCardVertical,
  useLikedProjects,
  useProjects
} from '@/entities/project'
import { getSortedTags, TagBadgeList } from '@/entities/tag'
import { CompetencyBadgeList } from '@/entities/competency'
import { PartnerRow } from '@/entities/partner'
import { buildRoute } from '@/shared/config'
import { ProjectSkeleton } from '@/shared/ui/skeleton'
import NoProjectsSVG from '@/shared/assets/no_projects.svg?react'

const fallbackProjectsData = { projects: [], total: 0 }

interface ProjectsGridProps {
  type?: 'liked' | 'recruiting' | 'in-progress' | 'all'
  filters?: boolean
  emptyFallback?: ReactElement
  excludeProjectIds?: ReadonlySet<string>
}

export default function ProjectsGrid({ type = 'all', filters = false, emptyFallback, excludeProjectIds }: ProjectsGridProps) {
  const navigate = useNavigate()

  const { tags, competencies, projectTypes, sort, isRelevanceSort, query, limit, page, setPage, reset } = useFilterStore()
  const {
    data: allProjectsData,
    isLoading: isAllLoading,
    isError: isAllError,
    refetch: refetchAll
  } = useProjects(
    {
      q: filters ? query : undefined,
      projectType: filters ? Array.from(projectTypes) : undefined,
      tagId: filters ? Array.from(tags) : undefined,
      status: type === 'recruiting' ? ['Recruiting', 'RecruitmentCompleted'] : type === 'in-progress' ? ['InProgress'] : undefined,
      roleTypeId: filters ? Array.from(competencies) : undefined,
      sort: filters ? (isRelevanceSort ? 'relevance' : sort) : undefined,
      limit: filters ? limit : undefined,
      offset: filters ? (page - 1) * limit : undefined
    },
    type !== 'liked'
  )
  const {
    data: likedProjectsData,
    isLoading: isLikedLoading,
    isError: isLikedError,
    refetch: refetchLiked
  } = useLikedProjects({}, type === 'liked')
  const { projects, total } = type !== 'liked' ? allProjectsData || fallbackProjectsData : likedProjectsData || fallbackProjectsData
  const isLoading = type !== 'liked' ? isAllLoading : isLikedLoading
  const isError = type !== 'liked' ? isAllError : isLikedError
  const refetch = type !== 'liked' ? refetchAll : refetchLiked

  useEffect(() => {
    if (filters && total > 0 && (page - 1) * limit >= total) {
      setPage(Math.max(1, Math.ceil(total / limit)))
    }
  }, [filters, total, page, limit, setPage])

  const visibleProjects = excludeProjectIds?.size
    ? projects.filter(p => !excludeProjectIds.has(p.id))
    : projects

  if (isLoading) {
    return (
      <div className={styles.body} aria-busy="true">
        {Array.from({ length: 16 }, (_, i) => (
          <ProjectSkeleton key={i} className={styles.skeleton} />
        ))}
      </div>
    )
  }

  if (!tags && !competencies && !projectTypes && !sort && !allProjectsData) {
    return <NoRecruitingBlock/>
  }

  if (isError) {
    return (
      <div className={styles.emptyContainer} role="alert">
        <div className={styles.wrapper}>
          <div>
            <h3>Не удалось загрузить проекты</h3>
            <button type="button" className={styles.clearButton} onClick={() => void refetch()}>
              Повторить попытку
            </button>
          </div>
        </div>
      </div>
    )
  }

  const hasActiveFilters =
    filters &&
    (projectTypes.size !== 0 ||
      tags.size !== 0 ||
      competencies.size !== 0 ||
      Boolean(query?.trim()))

  if (!total || visibleProjects.length === 0)
    return (
      emptyFallback ?? (
        <div className={styles.emptyContainer}>
          <div className={styles.wrapper}>
            <div>
              <NoProjectsSVG/>
              <h3>Нет подходящих проектов</h3>
              {hasActiveFilters && (
                <button type="button" className={styles.clearButton} onClick={reset}>
                  Сбросить все фильтры
                </button>
              )}
            </div>
          </div>
        </div>
      )
    )


  return (
    <div className={styles.body}>
      {visibleProjects.map(project => {
        const { id, liked, tags, primaryTag, roles } = project
        const competencies = [...roles]
          .sort((a, b) => (isRelevanceSort ? (b.relevance ?? 0) - (a.relevance ?? 0) : 0))
          .map(r => ({ id: r.roleId, name: r.meta.name, relevance: isRelevanceSort ? r.relevance : undefined }))

        const handleNavigate = () => {
          navigate(buildRoute.project(id))
        }

        return (
          <ProjectCardVertical
            key={project.id}
            className={styles.card}
            project={project}
            onClick={handleNavigate}
            headerSlot={
              <div className={styles.header}>
                <TagBadgeList visibleCount={1} tags={getSortedTags(tags, primaryTag)} />
                <LikeProjectButton
                  className={clsx(styles.like, liked && styles.visible)}
                  projectId={id}
                  projectTitle={project.meta.title}
                  liked={liked}
                  onClick={e => e.stopPropagation()}
                />
              </div>
            }
            bodySlot={<CompetencyBadgeList competencies={competencies} fixedRows className={styles.competencies} />}
            footerSlot={
              project.partner ? (
                <div className={styles.footer}>
                  <span className={styles.divider} />
                  <PartnerRow partner={project.partner} />
                </div>
              ) : undefined
            }
          />
        )
      })}
    </div>
  )
}
