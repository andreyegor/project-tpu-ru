import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import s from './CheckpointList.module.css'
import { EditCheckpointGroupButton, RemoveCheckpointGroupButton } from '@/features/manage-checkpoints'
import {
  CheckpointGroupCard,
  CheckpointGroupCardSkeleton,
  useCheckpointGroups,
  useCurrentCheckpointGroup,
  type CheckpointGroup
} from '@/entities/checkpoint'
import { useAllProjectsSnapshot, type Project } from '@/entities/project'
import { EmptyState, Input, Pagination, ScrollableList, mapDateToLocalString, projectPath } from '@/shared'

const GROUPS_FETCH_LIMIT = 100
const PAGE_SIZE = 10

const matchesSearch = (group: CheckpointGroup, linkedProjects: Project[], needle: string): boolean => {
  if (!needle) return true
  if (group.id.toLowerCase().includes(needle)) return true
  if (group.title?.toLowerCase().includes(needle)) return true
  if (
    linkedProjects.some(
      p => p.meta.title.toLowerCase().includes(needle) || p.id.toLowerCase().includes(needle)
    )
  ) {
    return true
  }
  return group.checkpoints.some(
    c =>
      c.title.toLowerCase().includes(needle) ||
      mapDateToLocalString(c.deadline).toLowerCase().includes(needle)
  )
}

export function CheckpointList() {
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)

  const currentQuery = useCurrentCheckpointGroup()
  const groupsQuery = useCheckpointGroups(GROUPS_FETCH_LIMIT, 0)
  const projectsQuery = useAllProjectsSnapshot()

  const currentGroup = currentQuery.data ?? null

  const projectsByCheckpointId = useMemo(() => {
    const map = new Map<string, Project[]>()
    for (const project of projectsQuery.data?.projects ?? []) {
      const groupId = project.checkpointGroup?.id
      if (!groupId) continue
      const existing = map.get(groupId)
      if (existing) {
        existing.push(project)
      } else {
        map.set(groupId, [project])
      }
    }
    return map
  }, [projectsQuery.data?.projects])

  const normalizedSearch = search.trim().toLowerCase()

  const filteredProjectGroups = useMemo(() => {
    const allGroups = groupsQuery.data?.checkpointGroups ?? []
    const baseGroups = normalizedSearch
      ? allGroups
      : allGroups.filter(g => g.id !== currentGroup?.id)

    return baseGroups.filter(group =>
      matchesSearch(group, projectsByCheckpointId.get(group.id) ?? [], normalizedSearch)
    )
  }, [groupsQuery.data?.checkpointGroups, currentGroup?.id, projectsByCheckpointId, normalizedSearch])

  const totalPages = Math.max(1, Math.ceil(filteredProjectGroups.length / PAGE_SIZE))
  const safePage = Math.min(page, totalPages)
  const visibleGroups = filteredProjectGroups.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE)

  const renderLinkedProjects = (groupId: string) => {
    const linked = projectsByCheckpointId.get(groupId) ?? []
    if (linked.length === 0) {
      return <p className={s.metaMuted}>Не привязан к проектам · ID: {groupId}</p>
    }
    return (
      <div className={s.projectsMeta}>
        <span className={s.metaLabel}>
          {linked.length === 1 ? 'Проект:' : `Проекты (${linked.length}):`}
        </span>
        <div className={s.projectLinks}>
          {linked.map(project => (
            <Link key={project.id} className={s.projectLink} to={projectPath(project.id)}>
              {project.meta.title}
            </Link>
          ))}
        </div>
      </div>
    )
  }

  const renderActions = (group: CheckpointGroup, note?: string) => (
    <>
      <EditCheckpointGroupButton group={group} note={note} />
      <RemoveCheckpointGroupButton group={group} />
    </>
  )

  return (
    <div className={s.container}>
      <ScrollableList listClassName={s.scrollContent}>
        <section className={s.section}>
          <div className={s.sectionHeader}>
            <h4 className={s.sectionTitle}>Основные КТ витрины</h4>
            <p className={s.sectionHint}>
              Набор контрольных точек, который сейчас отображается на главной витрины и в баннерах
            </p>
          </div>

          {currentQuery.isLoading ? (
            <CheckpointGroupCardSkeleton />
          ) : currentQuery.isError ? (
            <EmptyState
              tone='error'
              title='Не удалось загрузить основные КТ витрины'
              hint='Обновите страницу или попробуйте позже'
            />
          ) : currentGroup ? (
            <CheckpointGroupCard
              className={s.currentCard}
              group={currentGroup}
              headerBadge='Текущий сезон'
              actions={renderActions(
                currentGroup,
                'Эти даты используются витриной для расчёта этапов сезона и баннера набора.'
              )}
            >
              {renderLinkedProjects(currentGroup.id)}
            </CheckpointGroupCard>
          ) : (
            <EmptyState
              title='Активный набор для витрины не определён'
              hint='Создайте набор с актуальными датами, чтобы витрина могла показывать сроки сезона'
            />
          )}
        </section>

        <section className={s.section}>
          <div className={s.sectionHeader}>
            <h4 className={s.sectionTitle}>Контрольные точки проектов</h4>
            <p className={s.sectionHint}>
              Наборы дат, привязанные к конкретным проектам. Редактирование здесь обновляет даты во всех связанных проектах.
            </p>
          </div>

          <Input
            value={search}
            placeholder='Поиск по проекту, ID или дате КТ...'
            onChange={e => {
              setSearch(e.target.value)
              setPage(1)
            }}
            onClear={() => {
              setSearch('')
              setPage(1)
            }}
          />

          <div className={s.list}>
            {groupsQuery.isLoading ? (
              Array.from({ length: 4 }, (_, i) => <CheckpointGroupCardSkeleton key={i} />)
            ) : groupsQuery.isError ? (
              <EmptyState
                tone='error'
                title='Не удалось загрузить чекпоинты'
                hint='Обновите страницу или попробуйте позже'
              />
            ) : visibleGroups.length === 0 ? (
              <EmptyState
                title={normalizedSearch ? 'Ничего не найдено' : 'Других наборов чекпоинтов пока нет'}
                hint={normalizedSearch ? 'Попробуйте изменить запрос поиска' : undefined}
              />
            ) : (
              visibleGroups.map(g => {
                const linkedCount = projectsByCheckpointId.get(g.id)?.length ?? 0
                const isCurrent = g.id === currentGroup?.id
                return (
                  <CheckpointGroupCard
                    key={g.id}
                    className={isCurrent ? s.currentCard : undefined}
                    headerBadge={isCurrent ? 'Текущий сезон' : undefined}
                    group={g}
                    actions={renderActions(
                      g,
                      linkedCount > 1
                        ? `Этот набор используется в ${linkedCount} проектах — изменения применятся ко всем.`
                        : undefined
                    )}
                  >
                    {renderLinkedProjects(g.id)}
                  </CheckpointGroupCard>
                )
              })
            )}
          </div>

          {totalPages > 1 && (
            <Pagination totalPages={totalPages} currentPage={safePage} onPageSelect={setPage} />
          )}
        </section>
      </ScrollableList>
    </div>
  )
}
