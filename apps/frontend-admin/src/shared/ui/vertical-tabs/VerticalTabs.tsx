import { NavLink, useLocation } from 'react-router-dom'
import { useLayoutEffect, useRef, type ComponentPropsWithoutRef } from 'react'
import styles from './VerticalTabs.module.css'

export interface TabProps {
  name: string
  to: string
}

interface VerticalTabsProps extends Omit<ComponentPropsWithoutRef<'nav'>, 'children'> {
  items: TabProps[]
}

export function VerticalTabs({ items, className, ...props }: VerticalTabsProps) {
  const { pathname } = useLocation()
  const navRef = useRef<HTMLElement>(null)
  const indicatorRef = useRef<HTMLSpanElement>(null)

  useLayoutEffect(() => {
    const nav = navRef.current
    const indicator = indicatorRef.current
    if (!nav || !indicator) return

    const update = () => {
      const active = nav.querySelector<HTMLElement>('a[aria-current="page"]')
      if (!active) {
        indicator.style.opacity = '0'
        return
      }
      indicator.style.opacity = '1'
      indicator.style.width = `${active.offsetWidth}px`
      indicator.style.transform = `translateX(${active.offsetLeft}px)`
    }

    update()
    const frame = requestAnimationFrame(() => indicator.classList.add(styles.ready))
    const observer = new ResizeObserver(update)
    observer.observe(nav)

    return () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
    }
  }, [pathname, items])

  return (
    <nav ref={navRef} className={`${styles.list} ${className ?? ''}`} {...props}>
      <span ref={indicatorRef} className={styles.indicator} aria-hidden='true' />
      {items.map(tab => (
        <NavLink key={tab.name} to={tab.to} className={({ isActive }) => `${styles.tab} ${isActive ? styles.active : ''}`}>
          {tab.name}
        </NavLink>
      ))}
    </nav>
  )
}
