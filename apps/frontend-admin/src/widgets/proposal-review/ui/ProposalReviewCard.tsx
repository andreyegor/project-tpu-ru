import { useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import styles from './ProposalReviewCard.module.css'
import { useReviewProposal } from '@/features/manage-project'
import { useProjectById, type Project, type ProposalResponse } from '@/entities/project'
import { AgreeButton, projectPath, userPath } from '@/shared'

interface ProposalReviewCardProps {
  proposal: ProposalResponse
  currentProject?: Project
  showProjectLink?: boolean
}

type DiffEntry = {
  label: string
  before: ReactNode
  after: ReactNode
}

function userCustomer(userId: number, name?: string) {
  return (
    <Link className={styles.link} to={userPath(String(userId))}>
      Пользователь №{userId}{name && ` · ${name}`}
    </Link>
  )
}

const formatValue = (value: unknown): string => {
  if (value === undefined || value === null) return '—'
  if (typeof value === 'string') return value || '—'
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return value.length ? `${value.length} эл.` : 'Пусто'
  if (typeof value === 'object') return JSON.stringify(value)
  return '—'
}

function buildDiffEntries(proposal: ProposalResponse, project?: Project): DiffEntry[] {
  const patch = proposal.patch as Record<string, unknown>
  const entries: DiffEntry[] = []

  if (typeof patch.title === 'string') {
    entries.push({
      label: 'Название',
      before: project?.meta.title ?? '—',
      after: patch.title
    })
  }
  if (typeof patch.description === 'string') {
    entries.push({
      label: 'Описание',
      before: project?.meta.description ?? '—',
      after: patch.description
    })
  }
  if (typeof patch.partnerId === 'string' || typeof patch.userPartnerId === 'number') {
    const current = project?.partner
    entries.push({
      label: 'Заказчик',
      before: current?.userPartnerId != null
        ? userCustomer(current.userPartnerId, current.name)
        : current?.id ? `Организация №${current.id} · ${current.name}` : '—',
      after: typeof patch.userPartnerId === 'number'
        ? userCustomer(patch.userPartnerId)
        : `Организация №${formatValue(patch.partnerId)}`
    })
  }
  if (typeof patch.primaryTagId === 'string') {
    entries.push({
      label: 'Основной тег (ID)',
      before: project?.primaryTag.id ?? '—',
      after: patch.primaryTagId
    })
  }
  if (Array.isArray(patch.tagIds)) {
    entries.push({
      label: 'Дополнительные теги',
      before: project?.tags?.map(t => t.name).join(', ') || '—',
      after: patch.tagIds.join(', ') || '—'
    })
  }
  if (Array.isArray(patch.roles)) {
    entries.push({
      label: 'Роли (обновление)',
      before: project?.roles ? `${project.roles.length} рол.` : '—',
      after: `${patch.roles.length} рол.`
    })
  }
  if (Array.isArray(patch.roleIdsToDelete) && patch.roleIdsToDelete.length > 0) {
    entries.push({
      label: 'Удаляемые роли',
      before: '—',
      after: patch.roleIdsToDelete.join(', ')
    })
  }
  if (Array.isArray(patch.repository)) {
    entries.push({
      label: 'Репозиторий',
      before: 'Текущий список',
      after: formatValue(patch.repository)
    })
  }
  if (Array.isArray(patch.taskTracker)) {
    entries.push({
      label: 'Трекер задач',
      before: 'Текущий список',
      after: formatValue(patch.taskTracker)
    })
  }
  if (Array.isArray(patch.otherPlatforms)) {
    entries.push({
      label: 'Прочие платформы',
      before: 'Текущий список',
      after: formatValue(patch.otherPlatforms)
    })
  }
  if (Array.isArray(patch.customCheckpoints)) {
    entries.push({
      label: 'Индивидуальные чекпоинты',
      before: formatValue(project?.customCheckpoints),
      after: formatValue(patch.customCheckpoints)
    })
  }
  if (patch.prdMeta && typeof patch.prdMeta === 'object') {
    const prdPatch = patch.prdMeta as Record<string, unknown>
    const currentPrd = (project?.prdMeta ?? {}) as Record<string, unknown>
    for (const [key, nextVal] of Object.entries(prdPatch)) {
      if (nextVal !== undefined) {
        entries.push({
          label: `PRD: ${key}`,
          before: formatValue(currentPrd[key]),
          after: formatValue(nextVal)
        })
      }
    }
  }

  return entries
}

const formatDate = (iso: string) => {
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit'
  })
}

export function ProposalReviewCard({
  proposal,
  currentProject,
  showProjectLink = true
}: ProposalReviewCardProps) {
  const [comment, setComment] = useState('')
  const [validationError, setValidationError] = useState<string | null>(null)
  const reviewMutation = useReviewProposal()
  const fetchedProject = useProjectById(proposal.projectId, !currentProject)
  const resolvedProject = currentProject ?? fetchedProject.data

  const diffEntries = buildDiffEntries(proposal, resolvedProject)

  const handleReview = (verdict: 'Approved' | 'Rejected') => {
    const trimmed = comment.trim()
    if (verdict === 'Rejected' && !trimmed) {
      setValidationError('Укажите причину отклонения правок.')
      return
    }
    setValidationError(null)
    reviewMutation.mutate(
      {
        proposalId: proposal.id,
        projectId: proposal.projectId,
        body: {
          verdict,
          ...(trimmed ? { comment: trimmed } : {})
        }
      },
      {
        onSuccess: () => setComment('')
      }
    )
  }

  return (
    <article className={styles.card}>
      <header className={styles.header}>
        <div className={styles.meta}>
          {showProjectLink && (
            <Link className={styles.link} to={projectPath(proposal.projectId)}>
              Проект {proposal.projectId}
            </Link>
          )}
          <span className={styles.muted}>
            Автор:{' '}
            <Link className={styles.link} to={userPath(String(proposal.authorId))}>
              #{proposal.authorId}
            </Link>
          </span>
          <span className={styles.muted}>{formatDate(proposal.createdAt)}</span>
        </div>
        <span className={styles.badge}>Ожидает проверки</span>
      </header>

      <div className={styles.diffList}>
        {diffEntries.length === 0 ? (
          <p className={styles.muted}>Изменения не распознаны (проверьте карточку проекта).</p>
        ) : (
          diffEntries.map(entry => (
            <div key={entry.label} className={styles.diffRow}>
              <div className={styles.diffLabel}>{entry.label}</div>
              <div className={styles.diffValues}>
                <div className={styles.diffBefore}>
                  <span className={styles.diffTag}>Было</span>
                  <span>{entry.before}</span>
                </div>
                <div className={styles.diffAfter}>
                  <span className={styles.diffTag}>Станет</span>
                  <span>{entry.after}</span>
                </div>
              </div>
            </div>
          ))
        )}
      </div>

      <div className={styles.controls}>
        <textarea
          className={styles.textarea}
          placeholder='Комментарий модератора (обязателен при отклонении)'
          value={comment}
          onChange={e => {
            setComment(e.target.value)
            if (validationError) setValidationError(null)
          }}
          rows={2}
        />
        {validationError && (
          <p className={styles.error} role='alert'>
            {validationError}
          </p>
        )}
        <div className={styles.actions}>
          <AgreeButton
            type='button'
            isLoading={reviewMutation.isPending}
            onClick={() => handleReview('Approved')}
          >
            Одобрить правки
          </AgreeButton>
          <button
            type='button'
            className={styles.rejectBtn}
            disabled={reviewMutation.isPending}
            onClick={() => handleReview('Rejected')}
          >
            Отклонить
          </button>
        </div>
      </div>
    </article>
  )
}
