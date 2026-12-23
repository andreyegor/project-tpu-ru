import { Link } from 'react-router-dom'
import styles from './MainPage.module.css'
import { useComplaints } from '@/entities/complaint'
import { useProjectProposals, useProjectsStatusCounts } from '@/entities/project'
import {
  USER_CAPABILITIES,
  hasAnyCapability,
  hasCapability,
  useMe
} from '@/entities/user'
import { ROUTES } from '@/shared'

export const MainPage = () => {
  const { data: me } = useMe()
  const canSearchAny = hasCapability(me, USER_CAPABILITIES.CanSearchAnyProjects)
  const canReviewProjects = hasCapability(me, USER_CAPABILITIES.CanReviewProjects)
  const canManageComplaints = hasCapability(me, USER_CAPABILITIES.CanManageUserComplaints)
  const canManageRolesOrSkills = hasAnyCapability(me, [
    USER_CAPABILITIES.CanManageProjectRoleTypes,
    USER_CAPABILITIES.CanEditSkills
  ])

  const countsQuery = useProjectsStatusCounts(
    ['pending', 'needsrework', 'recruiting'],
    canSearchAny
  )
  const complaintsQuery = useComplaints(
    { offset: 0, limit: 1 },
    { enabled: canManageComplaints }
  )
  const proposalsQuery = useProjectProposals(
    { offset: 0, limit: 1 },
    canReviewProjects
  )

  const counts = countsQuery.data
  const pendingCount = counts?.pending
  const reworkCount = counts?.needsrework
  const recruitingCount = counts?.recruiting
  const openComplaintsCount = complaintsQuery.data?.total
  const pendingProposalsCount = proposalsQuery.data?.total

  const workLinks = [
    canSearchAny && {
      title: 'Модерация проектов',
      hint: 'Заявки на публикацию со статусом «На модерации»',
      to: `${ROUTES.PROJECTS}?status=pending`
    },
    canReviewProjects && {
      title: 'Правки опубликованных проектов',
      hint: 'Очередь предложенных изменений в проектах',
      to: ROUTES.PROPOSALS
    },
    {
      title: 'Все проекты',
      hint: 'Каталог витрины с фильтрами по статусу и типу',
      to: ROUTES.PROJECTS
    },
    {
      title: 'Пользователи',
      hint: 'Поиск профилей и просмотр участников',
      to: ROUTES.USERS
    },
    canManageRolesOrSkills && {
      title: 'Роли и компетенции',
      hint: 'Справочник проектных ролей и скиллов',
      to: ROUTES.ROLES
    },
    {
      title: 'Отчёты',
      hint: 'Воронка проектов, статус участия студентов и баллы по спринтам',
      to: ROUTES.REPORTS
    }
  ].filter(Boolean) as Array<{ title: string; hint: string; to: string }>

  const settingsLinks = [
    hasCapability(me, USER_CAPABILITIES.CanEditTags) && {
      title: 'Теги',
      hint: 'Группы и ключевые теги проектов',
      to: ROUTES.SETTINGS.TAGS
    },
    hasCapability(me, USER_CAPABILITIES.CanManagePartners) && {
      title: 'Партнёры',
      hint: 'Организации и внешние заказчики',
      to: ROUTES.SETTINGS.PARTNERS
    },
    hasCapability(me, USER_CAPABILITIES.CanEditCheckpoints) && {
      title: 'Чекпоинты',
      hint: 'Контрольные точки проектов',
      to: ROUTES.SETTINGS.CHECKPOINTS
    },
    hasCapability(me, USER_CAPABILITIES.CanEditPlatforms) && {
      title: 'Платформы',
      hint: 'Репозитории и трекеры задач',
      to: ROUTES.SETTINGS.PLATFORMS
    },
    canManageComplaints && {
      title: 'Жалобы',
      hint: 'Очередь обращений пользователей',
      to: ROUTES.SETTINGS.COMPLAINTS
    }
  ].filter(Boolean) as Array<{ title: string; hint: string; to: string }>

  return (
    <main className={styles.main}>
      <h2 className={styles.pageTitle}>Главная</h2>

      <section className={styles.summaryStrip} aria-label='Текущая сводка'>
        {canSearchAny && (
          <>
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
          </>
        )}

        {canReviewProjects && (
          <Link className={styles.metricCell} to={ROUTES.PROPOSALS}>
            <span className={styles.metricLabel}>Правки проектов</span>
            <strong
              className={`${styles.metricValue} ${
                typeof pendingProposalsCount === 'number' && pendingProposalsCount > 0
                  ? styles.toneWarn
                  : ''
              }`}
            >
              {typeof pendingProposalsCount === 'number' ? pendingProposalsCount : '—'}
            </strong>
          </Link>
        )}

        {canManageComplaints && (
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
        )}
      </section>

      <div className={styles.grid}>
        <section className={styles.sectionPanel}>
          <div className={styles.sectionHeader}>
            <h5>Проекты и люди</h5>
          </div>
          <div className={styles.linkList}>
            {workLinks.map(item => (
              <Link key={item.to} className={styles.linkRow} to={item.to}>
                <span className={styles.linkTitle}>{item.title}</span>
                <span className={styles.linkHint}>{item.hint}</span>
              </Link>
            ))}
          </div>
        </section>

        {settingsLinks.length > 0 && (
          <section className={styles.sectionPanel}>
            <div className={styles.sectionHeader}>
              <h5>Справочники и настройки</h5>
            </div>
            <div className={styles.linkList}>
              {settingsLinks.map(item => (
                <Link key={item.to} className={styles.linkRow} to={item.to}>
                  <span className={styles.linkTitle}>{item.title}</span>
                  <span className={styles.linkHint}>{item.hint}</span>
                </Link>
              ))}
            </div>
          </section>
        )}
      </div>
    </main>
  )
}
