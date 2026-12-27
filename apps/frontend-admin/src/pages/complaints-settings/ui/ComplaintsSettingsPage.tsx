import { useState } from 'react'
import { Link } from 'react-router-dom'
import styles from './ComplaintsSettingsPage.module.css'
import { useResolveComplaint } from '@/features/manage-complaints'
import { useComplaints, type ComplaintStatus } from '@/entities/complaint'
import { ConfirmModal, EmptyState, LoadingState, Pagination, userPath } from '@/shared'

const PAGE_LIMIT = 20

const STATUS_LABEL: Record<ComplaintStatus, string> = {
  Pending: 'Ожидает',
  Resolved: 'Принята',
  Dismissed: 'Отклонена'
}

export function ComplaintsSettingsPage() {
  const [page, setPage] = useState(1)
  const [pendingDecision, setPendingDecision] = useState<{
    id: string
    status: 'Resolved' | 'Dismissed'
  } | null>(null)

  const { data, isLoading, isError, isSuccess } = useComplaints({
    offset: (page - 1) * PAGE_LIMIT,
    limit: PAGE_LIMIT
  })
  const resolve = useResolveComplaint()
  const items = data?.items ?? []
  const total = data?.total ?? 0
  const totalPages = Math.max(1, Math.ceil(total / PAGE_LIMIT))

  const handleConfirm = () => {
    if (!pendingDecision) return
    resolve.mutate(pendingDecision, {
      onSuccess: () => {
        if (items.length === 1 && page > 1) {
          setPage(prev => prev - 1)
        }
        setPendingDecision(null)
      }
    })
  }

  return (
    <div className={styles.container}>
      <div className={`${styles.row} ${styles.head}`}>
        <span>Статус</span>
        <span>Причина</span>
        <span>На кого</span>
        <span>Кто</span>
        <span>Действия</span>
      </div>
      <div className={styles.list}>
        {isLoading && <LoadingState variant='section' label='Загружаем жалобы...' />}
        {isError && (
          <EmptyState
            tone='error'
            title='Не удалось загрузить жалобы'
            hint='Обновите страницу или попробуйте позже'
          />
        )}
        {isSuccess && items.length === 0 ? (
          <EmptyState title='Жалоб нет' hint='Новые обращения появятся здесь автоматически' />
        ) : (
          items.map(item => (
            <div key={item.id} className={styles.row}>
              <span
                className={`${styles.badge} ${
                  item.status === 'Pending'
                    ? styles.pending
                    : item.status === 'Resolved'
                      ? styles.resolved
                      : styles.dismissed
                }`}
              >
                {STATUS_LABEL[item.status]}
              </span>
              <span>{item.reason}</span>
              <Link className={styles.link} to={userPath(item.targetUserId)}>
                {item.targetUserId}
              </Link>
              <Link className={styles.link} to={userPath(item.reporterId)}>
                {item.reporterId}
              </Link>
              <div className={styles.actions}>
                {item.status === 'Pending' ? (
                  <>
                    <button
                      type='button'
                      className={styles.button}
                      disabled={resolve.isPending}
                      onClick={() => setPendingDecision({ id: item.id, status: 'Resolved' })}
                    >
                      Принять
                    </button>
                    <button
                      type='button'
                      className={`${styles.button} ${styles.danger}`}
                      disabled={resolve.isPending}
                      onClick={() => setPendingDecision({ id: item.id, status: 'Dismissed' })}
                    >
                      Отклонить
                    </button>
                  </>
                ) : (
                  <span className={styles.dismissed}>—</span>
                )}
              </div>
            </div>
          ))
        )}
      </div>

      {totalPages > 1 && (
        <Pagination currentPage={page} totalPages={totalPages} onPageSelect={setPage} />
      )}

      <ConfirmModal
        isOpened={Boolean(pendingDecision)}
        isPending={resolve.isPending}
        text={
          pendingDecision?.status === 'Resolved'
            ? `Принять жалобу #${pendingDecision.id}?`
            : pendingDecision?.status === 'Dismissed'
              ? `Отклонить жалобу #${pendingDecision.id}?`
              : undefined
        }
        onReject={() => setPendingDecision(null)}
        onSubmit={handleConfirm}
      />
    </div>
  )
}
