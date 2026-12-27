import { useEffect } from 'react'
import { useLocation } from 'react-router-dom'
import DiagramIcon from '../../assets/diagram.svg?react'
import FolderIcon from '../../assets/folder.svg?react'
import GearIcon from '../../assets/gear.svg?react'
import HammerIcon from '../../assets/hammer.svg?react'
import LayoutIcon from '../../assets/layout.svg?react'
import UsersIcon from '../../assets/users.svg?react'
import styles from './SideBar.module.css'
import { NavButton } from '../NavButton/NavButton'
import { useLogout } from '@/features/auth'
import { ThemeToggler } from '@/features/theme-toggler'
import {
  USER_CAPABILITIES,
  UserSlot,
  UserSlotSkeleton,
  hasAnyCapability,
  hasAnySettingsAccess,
  hasCapability,
  useAuthStore,
  useMe
} from '@/entities/user'
import { CloseButton, Logo, ROUTES } from '@/shared'

interface SideBarProps {
  isOpen?: boolean
  onClose?: () => void
}

export function SideBar({ isOpen = false, onClose }: SideBarProps) {
  const status = useAuthStore(s => s.status)
  const { data: user } = useMe(status === 'authenticated')
  const logoutMutation = useLogout()
  const location = useLocation()

  useEffect(() => {
    onClose?.()
  }, [location.pathname, onClose])

  useEffect(() => {
    if (!isOpen) return
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose?.()
      }
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [isOpen, onClose])

  const canReviewProjects = hasCapability(user, USER_CAPABILITIES.CanReviewProjects)
  const canManageRolesOrSkills = hasAnyCapability(user, [
    USER_CAPABILITIES.CanManageProjectRoleTypes,
    USER_CAPABILITIES.CanEditSkills
  ])
  const canOpenSettings = hasAnySettingsAccess(user)

  const buttons = [
    { name: 'Главная', icon: LayoutIcon, to: ROUTES.MAIN, visible: true },
    { name: 'Проекты', icon: FolderIcon, to: ROUTES.PROJECTS, visible: true },
    { name: 'Правки проектов', icon: FolderIcon, to: ROUTES.PROPOSALS, visible: canReviewProjects },
    { name: 'Пользователи', icon: UsersIcon, to: ROUTES.USERS, visible: true },
    { name: 'Роли', icon: HammerIcon, to: ROUTES.ROLES, visible: canManageRolesOrSkills },
    { name: 'Отчёты', icon: DiagramIcon, to: ROUTES.REPORTS, visible: true },
    { name: 'Настройки', icon: GearIcon, to: ROUTES.SETTINGS.BASE, visible: canOpenSettings }
  ].filter(item => item.visible)

  return (
    <>
      {isOpen && (
        <button
          type='button'
          className={styles.backdrop}
          aria-label='Закрыть меню'
          onClick={onClose}
        />
      )}
      <aside className={`${styles.sideBar} ${isOpen ? styles.open : ''}`}>
        <div className={styles.brandBar}>
          <Logo />
          <div className={styles.brandActions}>
            <ThemeToggler />
            {onClose && (
              <CloseButton
                className={styles.mobileClose}
                aria-label='Закрыть меню'
                onClick={onClose}
              />
            )}
          </div>
        </div>
        <span className={styles.divider} />
        <nav className={styles.buttonList} aria-label='Основная навигация'>
          {buttons.map(button => (
            <NavButton to={button.to} key={button.name} Icon={button.icon}>
              {button.name}
            </NavButton>
          ))}
        </nav>
        <span className={styles.divider} />
        <div className={styles.footer}>
          {user ? <UserSlot user={user} /> : <UserSlotSkeleton />}
          <button
            type='button'
            className={styles.logoutBtn}
            disabled={logoutMutation.isPending}
            onClick={() => logoutMutation.mutate()}
          >
            {logoutMutation.isPending ? 'Выход...' : 'Выйти'}
          </button>
        </div>
      </aside>
    </>
  )
}
