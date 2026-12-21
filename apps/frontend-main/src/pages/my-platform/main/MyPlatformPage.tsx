import clsx from 'clsx'
import { useEffect, useRef } from 'react'
import styles from './MyPlatformPage.module.css'
import { MyPlatformBanner } from './MyPlatformBanner'
import { MyPlatformProjectsWidgets } from './MyPlatformProjectsWidgets'
import {
  Avatar,
  getSwitchableRoles,
  ROLES_TRANSLATIONS,
  TeamUserCard,
  useMe,
  useMyScores,
  usePreferencesStore,
  UserRowSkeleton,
  type UserSwitchableRole
} from '@/entities/user'
import {
  getStudentProjectHours,
  isActiveParticipatingProject,
  useParticipatingProjects,
  useProjectTimesheetSummary
} from '@/entities/project'
import { FloatingTabs, type FloatingTabItem } from '@/shared/ui/floating-tabs'
import { ComplaintBlock } from '@/features/file-complaint'
import { StagesWidget } from '@/widgets/stages-widget'
import { YourPointsWidget } from './your-points/YourPointsWidget'
import type { ClosingDiscipline } from './your-points/model/types'

export function MyPlatformPage() {
  const { data: me } = useMe()
  const { preferredRoleType, setPreferredRoleType } = usePreferencesStore()

  const { data: scoresData, isLoading: isScoresLoading } = useMyScores(Boolean(me?.id))
  const { data: participatingData, isLoading: isParticipatingLoading } = useParticipatingProjects({ limit: 100 }, Boolean(me?.id))
  // Архив / NotImplemented / Completed / Rejected не считаются активными —
  // только «живые» проекты попадают в баллы и ощущение «есть активный проект».
  const activeProject = (participatingData?.projects ?? []).find(isActiveParticipatingProject)
  const { data: timesheetSummary, isLoading: isTimesheetLoading } = useProjectTimesheetSummary(activeProject?.id, Boolean(activeProject?.id))

  const isDisciplinesLoading = isParticipatingLoading || (Boolean(activeProject?.id) && isTimesheetLoading)
  const activeProjectHours = getStudentProjectHours(timesheetSummary, me?.id)

  const disciplines: ClosingDiscipline[] = activeProject
    ? [
        {
          // title: activeProject.meta?.title || 'УИРС',
          title: 'УИРС',
          currentProgress: activeProjectHours,
          maxProgress: 100
        }
      ]
    : []

  const switchableRoles = getSwitchableRoles(me ? me.roles : [])
  const tabItems: FloatingTabItem<UserSwitchableRole['type']>[] = [...switchableRoles]
    .sort((a, b) => a.weight - b.weight)
    .map(role => ({ label: ROLES_TRANSLATIONS[role.type], value: role.type }))

  const scrollRef = useRef<HTMLDivElement>(null)
  const sideRef = useRef<HTMLDivElement>(null)

  const userRowRef = useRef<HTMLDivElement>(null)
  const heroRef = useRef<HTMLDivElement>(null)

  const coverRef = useRef<HTMLSpanElement>(null)
  const coverFixedRef = useRef<HTMLSpanElement>(null)
  const coverShapedRef = useRef<HTMLSpanElement>(null)

  useEffect(() => {
    const row = userRowRef.current
    const hero = heroRef.current
    const cover = coverRef.current
    const coverFixed = coverFixedRef.current
    const coverShaped = coverShapedRef.current

    const scroller = scrollRef.current
    const side = sideRef.current

    let sideBaseTop = 0
    let sideHeight = 0
    let viewportPaddingTop = 0
    let rowTop = 0
    let rowBottom = 0

    let heroBottomInContent = 0

    const measure = () => {
      if (!scroller || !side || !hero) return

      const scrollerRect = scroller.getBoundingClientRect()
      const heroRect = hero.getBoundingClientRect()
      const scrollerStyle = window.getComputedStyle(scroller)
      sideBaseTop = heroRect.top - scrollerRect.top + scroller.scrollTop
      viewportPaddingTop = parseFloat(scrollerStyle.paddingTop)

      const availableHeight = scroller.clientHeight - sideBaseTop - parseFloat(scrollerStyle.paddingBottom)
      side.style.setProperty('--sidebar-min-height', `${Math.max(0, availableHeight)}px`)
      sideHeight = side.offsetHeight

      if (row) {
        const rowRect = row.getBoundingClientRect()
        rowTop = rowRect.top
        rowBottom = rowRect.bottom
      }

      heroBottomInContent = heroRect.bottom + scroller.scrollTop
    }

    const updateSide = () => {
      if (!scroller || !side || !row) return

      if (window.innerWidth <= 768) {
        side.style.top = ''
        return
      }

      const viewportHeight = scroller.clientHeight
      const stopAt = sideBaseTop + sideHeight - viewportHeight

      if (stopAt <= 1) {
        side.style.top = `${rowBottom - rowTop + 8}px`
        return
      }

      const scrollTop = scroller.scrollTop
      if (scrollTop - stopAt < 0) {
        side.style.top = `${-scrollTop}px`
      } else {
        side.style.top = `${viewportHeight - sideHeight - viewportPaddingTop}px`
      }
    }

    const updateCovers = () => {
      if (!scroller) return

      const rowBottomViewport = rowBottom + 8
      const heroBottomViewport = heroBottomInContent - scroller.scrollTop + 36

      const mobileHeroBottom = heroBottomInContent ? heroBottomInContent - scroller.scrollTop + 18 : 468 - scroller.scrollTop
      const stopAt = window.innerWidth > 768 ? Math.max(heroBottomViewport, rowBottomViewport) : Math.max(0, mobileHeroBottom)

      if (coverFixed) coverFixed.style.setProperty('--fixedCoverHeight', `${rowBottom + 8}px`)
      if (cover) cover.style.setProperty('--scrollableCoverHeight', `${stopAt}px`)
      if (coverShaped) coverShaped.style.setProperty('--shapedCoverTop', `${stopAt}px`)
    }

    let ticking = false
    const updateAll = () => {
      updateSide()
      updateCovers()
    }

    const onScroll = () => {
      if (!ticking) {
        requestAnimationFrame(() => {
          updateAll()
          ticking = false
        })
        ticking = true
      }
    }

    let resizeFrame: number | undefined
    const onResize = () => {
      if (resizeFrame !== undefined) return
      resizeFrame = requestAnimationFrame(() => {
        resizeFrame = undefined
        measure()
        updateAll()
      })
    }

    const observer = new ResizeObserver(onResize)
    if (scroller) observer.observe(scroller)
    if (side) observer.observe(side)
    if (hero) observer.observe(hero)

    onResize()

    window.addEventListener('resize', onResize)
    scroller?.addEventListener('scroll', onScroll, { passive: true })

    return () => {
      observer.disconnect()
      if (resizeFrame !== undefined) cancelAnimationFrame(resizeFrame)
      window.removeEventListener('resize', onResize)
      scroller?.removeEventListener('scroll', onScroll)
    }
  }, [me])

  const isHeroWrapperVisible = switchableRoles.some(role => role.type !== 'Student')
  const isFloatingTabsVisible = switchableRoles.length > 1 && preferredRoleType

  const userRow = me ? (
    <TeamUserCard
      userId={me.id}
      avatar={<Avatar userId={me.id} picture={me.profilePicture} fallbackType={'user'} size={'40px'} strokeColor={'grey'} />}
      firstName={me.meta.firstName}
      lastName={me.meta.lastName}
      nameTextStyle={'ALS'}
      nameSubtextStyle={'OS-10-400'}
      nameStyle={'normal'}
      roles={me.competencies}
    />
  ) : (
    <UserRowSkeleton className={styles.skeleton} />
  )

  return (
    <div className={styles.scrollContainer} ref={scrollRef}>
      <div className={clsx(styles.container, preferredRoleType && styles[preferredRoleType])}>
        <span className={clsx(styles.cover, styles.scrollable)} ref={coverRef} />
        <span className={clsx(styles.cover, styles.fixed)} ref={coverFixedRef} />
        <span className={clsx(styles.cover, styles.shaped)} ref={coverShapedRef} />
        <div className={styles.side} ref={sideRef}>
          <YourPointsWidget
            tpuPoints={scoresData?.totalScore}
            isPointsLoading={isScoresLoading}
            disciplines={disciplines}
            isDisciplinesLoading={isDisciplinesLoading}
          />
          <div className={styles.complaint}>
            <ComplaintBlock />
          </div>
        </div>

        <div className={styles.userRow} ref={userRowRef}>
          {userRow}
        </div>

        <h1 className={clsx(styles.title, 'ellipsis')}>С возвращением{me && `, ${me?.meta.firstName}`}!</h1>

        {isFloatingTabsVisible && (
          <FloatingTabs className={styles.switch} value={preferredRoleType} items={tabItems} onChange={setPreferredRoleType} />
        )}

        <div className={styles.hero} ref={heroRef}>
          <MyPlatformBanner>{isHeroWrapperVisible ? <StagesWidget /> : undefined}</MyPlatformBanner>
          {!isHeroWrapperVisible && <StagesWidget />}
        </div>

        <div className={styles.projects}>
          <MyPlatformProjectsWidgets />
        </div>
      </div>
    </div>
  )
}
