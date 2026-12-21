import { Link } from 'react-router-dom'
import styles from './MainPage.module.css'
import { useComplaints } from '@/entities/complaint'
import { useProjectsStatusCounts } from '@/entities/project'
import { ROUTES } from '@/shared'

const WORK_LINKS = [
  {
    title: 'Модерация проектов',
    hint: 'Заявки на публикацию со статусом «На модерации»',
    to: `${ROUTES.PROJECTS}?status=pending`
  },
  {
    title: 'Все проекты',
    hint: 'Каталог витрины с фильтрами по статусу и типу',
    to: ROUTES.PROJECTS
  },
  {
    title: 'Пользователи',
    hint: 'Поиск профилей и назначение ролей',
    to: ROUTES.USERS
  },
  {
    title: 'Роли и компетенции',
    hint: 'Справочник проектных ролей и скиллов',
    to: ROUTES.ROLES
  },
  {
    title: 'Отчёты',
    hint: 'Воронка проектов, статус участия студентов и баллы по спринтам',
    to: ROUTES.REPORTS
  }
]

const SETTINGS_LINKS = [
  {
    title: 'Теги',
    hint: 'Группы и ключевые теги проектов',
    to: ROUTES.SETTINGS.TAGS
  },
  {
    title: 'Партнёры',
    hint: 'Организации и внешние заказчики',
    to: ROUTES.SETTINGS.PARTNERS
  },
  {
    title: 'Чекпоинты',
    hint: 'Контрольные точки проектов',
    to: ROUTES.SETTINGS.CHECKPOINTS
  },
  {
    title: 'Платформы',
    hint: 'Репозитории и трекеры задач',
    to: ROUTES.SETTINGS.PLATFORMS
  },
  {
    title: 'Жалобы',
    hint: 'Очередь обращений пользователей',
    to: ROUTES.SETTINGS.COMPLAINTS
  }
]

export const MainPage = () => {
  const countsQuery = useProjectsStatusCounts(['pending', 'needsrework', 'recruiting'])
  const complaintsQuery = useComplaints({ offset: 0, limit: 50 })

  const counts = countsQuery.data
  const pendingCount = counts?.pending
  const reworkCount = counts?.needsrework
  const recruitingCount = counts?.recruiting
  const openComplaintsCount = complaintsQuery.data
    ? complaintsQuery.data.items.filter(item => item.status === 'Pending').length
    : undefined

  return (
    <main className={styles.main}>
      <h2 className={styles.pageTitle}>Главная</h2>

      <section className={styles.summaryStrip} aria-label='Текущая сводка'>
        <Link className={styles.metricCell} to={`${ROUTES.PROJECTS}?status=pending`}>
          <span className={styles.metricLabel}>На модерации</span>
          <strong
            className={`${styles.metricValue} ${
              typeof pendingCount === 'number' && pendingCount > 0 ? styles.toneWarn : ''
            }`}
          >
            {typeof pendingCount === 'number' ? pendingCount : '—'}
          </strong>
        </Link>

        <Link className={styles.metricCell} to={`${ROUTES.PROJECTS}?status=needsrework`}>
          <span className={styles.metricLabel}>На доработке</span>
          <strong className={styles.metricValue}>
            {typeof reworkCount === 'number' ? reworkCount : '—'}
          </strong>
        </Link>

        <Link className={styles.metricCell} to={`${ROUTES.PROJECTS}?status=recruiting`}>
          <span className={styles.metricLabel}>Набор открыт</span>
          <strong
            className={`${styles.metricValue} ${
              typeof recruitingCount === 'number' && recruitingCount > 0 ? styles.toneGood : ''
            }`}
          >
            {typeof recruitingCount === 'number' ? recruitingCount : '—'}
          </strong>
        </Link>

        <Link className={styles.metricCell} to={ROUTES.SETTINGS.COMPLAINTS}>
          <span className={styles.metricLabel}>Открытые жалобы</span>
          <strong
            className={`${styles.metricValue} ${
              typeof openComplaintsCount === 'number' && openComplaintsCount > 0
                ? styles.toneBad
                : ''
            }`}
          >
            {typeof openComplaintsCount === 'number' ? openComplaintsCount : '—'}
          </strong>
        </Link>
      </section>

      <div className={styles.grid}>
        <section className={styles.sectionPanel}>
          <div className={styles.sectionHeader}>
            <h5>Проекты и люди</h5>
          </div>
          <div className={styles.linkList}>
            {WORK_LINKS.map(item => (
              <Link key={item.to} className={styles.linkRow} to={item.to}>
                <span className={styles.linkTitle}>{item.title}</span>
                <span className={styles.linkHint}>{item.hint}</span>
              </Link>
            ))}
          </div>
        </section>

        <section className={styles.sectionPanel}>
          <div className={styles.sectionHeader}>
            <h5>Справочники и настройки</h5>
          </div>
          <div className={styles.linkList}>
            {SETTINGS_LINKS.map(item => (
              <Link key={item.to} className={styles.linkRow} to={item.to}>
                <span className={styles.linkTitle}>{item.title}</span>
                <span className={styles.linkHint}>{item.hint}</span>
              </Link>
            ))}
          </div>
        </section>
      </div>
    </main>
  )
}
