import { useState } from 'react'
import styles from './ProposalsPage.module.css'
import { ProposalReviewCard } from '@/widgets/proposal-review'
import { useProjectProposals } from '@/entities/project'
import { Card, LoadingState, Pagination } from '@/shared'

const PAGE_LIMIT = 10

export function ProposalsPage() {
  const [page, setPage] = useState(1)
  const offset = (page - 1) * PAGE_LIMIT
  const query = useProjectProposals({ offset, limit: PAGE_LIMIT })

  const items = query.data?.items ?? []
  const total = query.data?.total ?? 0
  const totalPages = Math.max(1, Math.ceil(total / PAGE_LIMIT))

  return (
    <div className={styles.page}>
      <header className={styles.header}>
        <h1 className={styles.title}>Правки опубликованных проектов</h1>
        {!query.isLoading && !query.isError && (
          <span className={styles.counter}>Ожидают: {total}</span>
        )}
      </header>

      {query.isLoading ? (
        <LoadingState label='Загрузка очереди правок...' />
      ) : query.isError ? (
        <Card title='Ошибка загрузки'>
          <p className={styles.text}>Не удалось загрузить предложенные правки проектов.</p>
          <button
            type='button'
            className={styles.retryBtn}
            onClick={() => {
              void query.refetch()
            }}
          >
            Повторить
          </button>
        </Card>
      ) : items.length === 0 ? (
        <Card title='Очередь пуста'>
          <p className={styles.text}>Ожидающих предложений об изменении проектов сейчас нет.</p>
        </Card>
      ) : (
        <>
          <div className={styles.list}>
            {items.map(proposal => (
              <ProposalReviewCard key={proposal.id} proposal={proposal} showProjectLink />
            ))}
          </div>
          {totalPages > 1 && (
            <Pagination
              currentPage={page}
              totalPages={totalPages}
              onPageSelect={setPage}
            />
          )}
        </>
      )}
    </div>
  )
}
