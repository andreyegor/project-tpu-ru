import { useCallback, useState } from 'react'
import { Outlet } from 'react-router-dom'
import styles from './MainLayout.module.css'
import { SideBar } from '@/widgets/side-bar'
import { Logo } from '@/shared'

export const MainLayout = () => {
  const [isMenuOpen, setIsMenuOpen] = useState(false)
  const closeMenu = useCallback(() => setIsMenuOpen(false), [])

  return (
    <main className={styles.page}>
      <SideBar isOpen={isMenuOpen} onClose={closeMenu} />
      <section className={styles.container}>
        <header className={styles.mobileHeader}>
          <button
            type='button'
            className={styles.menuButton}
            aria-label='Открыть меню'
            aria-expanded={isMenuOpen}
            onClick={() => setIsMenuOpen(true)}
          >
            ☰
          </button>
          <Logo />
        </header>
        <div className={styles.content}>
          <Outlet />
        </div>
      </section>
    </main>
  )
}
