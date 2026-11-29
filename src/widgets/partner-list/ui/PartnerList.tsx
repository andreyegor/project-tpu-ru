import styles from './PartnerList.module.css'
import { PartnerSlot, PartnerSlotSkeleton, usePartnersByName } from '@/entities/partner'
import { EmptyState, Pagination, ScrollableList, SearchInput, useQueryFilters, useQuerySync } from '@/shared'

export function PartnerList() {
  const { page, setPage, limit, offset, query, setQuery } = useQueryFilters()
  const [localQuery, setLocalQuery] = useQuerySync(query, setQuery)

  const { data, isSuccess, isLoading, isError } = usePartnersByName(query.toLowerCase(), offset, limit)
  const { partners, total } = data || { partners: [], total: 0 }

  const totalPages = Math.ceil(total / limit) || 1

  return (
    <div className={styles.container}>
      <SearchInput
        value={localQuery}
        onChange={e => setLocalQuery(e.target.value)}
        onClear={() => setLocalQuery('')}
        placeholder={'Найти партнёра...'}
      />
      <ScrollableList>
        {isLoading && Array.from({ length: 3 }, (_, i) => <PartnerSlotSkeleton key={i} isClickable={true} />)}
        {isError && <EmptyState tone='error' title='Не удалось загрузить партнёров' hint='Обновите страницу или попробуйте позже' />}
        {isSuccess && partners.length === 0 ? (
          <EmptyState title={query ? 'Ничего не нашлось' : 'Партнёров пока нет'} hint={query ? 'Попробуйте изменить запрос' : undefined} />
        ) : (
          partners.map(partner => <PartnerSlot key={partner.id} partner={partner} className={styles.partner} />)
        )}
      </ScrollableList>
      {totalPages !== 1 && <Pagination currentPage={page} totalPages={totalPages} onPageSelect={setPage} />}
    </div>
  )
}
