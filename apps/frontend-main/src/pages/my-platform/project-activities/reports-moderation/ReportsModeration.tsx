import { useState } from 'react'
import { Link } from 'react-router-dom'
import styles from './ReportsModeration.module.css'
import { useModerationComplaints, useResolveComplaint, type Complaint } from '@/entities/complaint'
import { useMe } from '@/entities/user'
import { buildRoute } from '@/shared/config'
import { EmptyBlanking } from '@/shared/ui/empty-blanking'
import { Pagination } from '@/shared/ui/Pagination'
import { GreyButton, OutlineButton } from '@/shared/ui/elements/buttons'
import { Skeleton } from '@/shared/ui/skeleton'

const PAGE_LIMIT = 20

const formatDate = (iso: string) => {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export const ReportsModeration = () => {
  const { data: me } = useMe()
  const canManageComplaints = Boolean(me?.capabilities?.includes('CanManageUserComplaints'))
  const [page, setPage] = useState(1)
  const [pendingActionId, setPendingActionId] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  const { data, isLoading, isError, refetch } = useModerationComplaints(
    { offset: (page - 1) * PAGE_LIMIT, limit: PAGE_LIMIT },
    canManageComplaints
  )
  const resolveMutation = useResolveComplaint()

  if (!canManageComplaints) {
    return (
      <div className={styles.content}>
        <EmptyBlanking text="У вас нет права на обработку жалоб" />
      </div>
    )
  }

  const items: Complaint[] = data?.items ?? []
  const total = data?.total ?? 0
  const totalPages = Math.max(1, Math.ceil(total / PAGE_LIMIT))

  const handleResolve = (id: string, status: 'Resolved' | 'Dismissed') => {
    setActionError(null)
    setPendingActionId(id)
    resolveMutation.mutate(
      { id, payload: { status } },
      {
        onSuccess: () => {
          if (items.length === 1 && page > 1) {
            setPage(prev => prev - 1)
          }
        },
        onError: () => {
          setActionError('Не удалось сохранить решение по жалобе. Попробуйте ещё раз.')
        },
        onSettled: () => setPendingActionId(null),
      }
    )
  }

  return (
    <div className={styles.content}>
      <header className={styles.header}>
        <h2 className={styles.title}>Очередь жалоб</h2>
        {!isLoading && !isError && <span className={styles.counter}>Ожидают: {total}</span>}
      </header>

      {actionError && (
        <p className={styles.errorText} role="alert">
          {actionError}
        </p>
      )}

      {isLoading ? (
        <div className={styles.list} aria-busy="true">
          {[1, 2, 3].map(i => (
            <Skeleton key={i} width="100%" height="180px" borderRadius="20px" />
          ))}
        </div>
      ) : isError ? (
        <div className={styles.stateBox}>
          <p className={styles.errorText}>Не удалось загрузить список жалоб</p>
          <GreyButton textButton="Повторить" onClick={() => { void refetch() }} />
        </div>
      ) : items.length === 0 ? (
        <div className={styles.emptyBox}>
          <EmptyBlanking text="Ожидающих жалоб нет" />
        </div>
      ) : (
        <>
          <ul className={styles.list}>
            {items.map(complaint => {
              const isBusy = resolveMutation.isPending && pendingActionId === complaint.id
              return (
                <li key={complaint.id} className={styles.card}>
                  <div className={styles.meta}>
                    <div className={styles.metaLeft}>
                      <span className={styles.id}>#{complaint.id}</span>
                      <span className={styles.statusBadge}>
                        <span className={styles.statusDot} aria-hidden="true" />
                        Ожидает
                      </span>
                    </div>
                    <span className={styles.date}>{formatDate(complaint.createdAt)}</span>
                  </div>

                  <p className={styles.reason}>{complaint.reason}</p>

                  <div className={styles.users}>
                    <span className={styles.userItem}>
                      Автор:{' '}
                      <Link className={styles.link} to={buildRoute.profileById(String(complaint.reporterId))}>
                        Пользователь #{complaint.reporterId}
                      </Link>
                    </span>
                    <span className={styles.userItem}>
                      Адресат:{' '}
                      <Link className={styles.link} to={buildRoute.profileById(String(complaint.targetUserId))}>
                        Пользователь #{complaint.targetUserId}
                      </Link>
                    </span>
                  </div>

                  <div className={styles.actions}>
                    <OutlineButton
                      textButton={isBusy ? 'Сохраняем…' : 'Принять'}
                      disabled={isBusy}
                      onClick={() => handleResolve(complaint.id, 'Resolved')}
                    />
                    <button
                      type="button"
                      className={styles.dismissButton}
                      disabled={isBusy}
                      onClick={() => handleResolve(complaint.id, 'Dismissed')}
                    >
                      Отклонить
                    </button>
                  </div>
                </li>
              )
            })}
          </ul>

          {totalPages > 1 && (
            <div className={styles.pagination}>
              <Pagination currentPage={page} totalPages={totalPages} onPageSelect={setPage} />
            </div>
          )}
        </>
      )}
    </div>
  )
}
