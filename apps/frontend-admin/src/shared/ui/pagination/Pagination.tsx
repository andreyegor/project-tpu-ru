import { ChevronLeftIcon } from '../../assets'
import { getPaginationRange, type PaginationRange } from './getPaginationRange'
import styles from './Pagination.module.css'

interface PaginationProps {
  totalPages?: number
  currentPage?: number
  onPageSelect?: (page: number) => void
}

export function Pagination({ totalPages = 1, currentPage = 1, onPageSelect = () => {} }: PaginationProps) {
  const pages: PaginationRange = getPaginationRange(currentPage, totalPages)

  const handleSelectPage = (page: number) => {
    if (page !== currentPage) {
      onPageSelect(page)
    }
  }

  const handlePrevPage = () => {
    if (currentPage > 1) {
      onPageSelect(currentPage - 1)
    }
  }

  const handleNextPage = () => {
    if (currentPage < totalPages) {
      onPageSelect(currentPage + 1)
    }
  }

  return (
    <nav className={styles.pagination} aria-label='Страницы'>
      <button
        type='button'
        className={`${styles.chevron} ${styles.left}`}
        onClick={handlePrevPage}
        disabled={currentPage <= 1}
        aria-label='Предыдущая страница'
      >
        <ChevronLeftIcon className={styles.chevronIcon} aria-hidden='true' />
      </button>
      <ul className={styles.pagesList}>
        {pages.map((page, i) =>
          page === '...' ? (
            <li key={i} className={styles.dots} aria-hidden='true'>
              …
            </li>
          ) : (
            <li key={i}>
              <button
                type='button'
                className={`${styles.page} ${currentPage === page ? styles.active : ''}`}
                onClick={() => handleSelectPage(page)}
                aria-label={`Страница ${page}`}
                aria-current={currentPage === page ? 'page' : undefined}
              >
                {page}
              </button>
            </li>
          )
        )}
      </ul>
      <button
        type='button'
        className={styles.chevron}
        onClick={handleNextPage}
        disabled={currentPage >= totalPages}
        aria-label='Следующая страница'
      >
        <ChevronLeftIcon className={styles.chevronIcon} aria-hidden='true' />
      </button>
    </nav>
  )
}
