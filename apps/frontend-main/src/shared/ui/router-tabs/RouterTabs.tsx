import { useLocation, useNavigate } from 'react-router-dom'
import clsx from 'clsx'
import styles from './RouterTabs.module.css'
import { FloatingTabs } from '../floating-tabs/ui/FloatingTabs'

export type TabItem = {
  label: string
  to: string
}

interface RouterTabsProps {
  items: TabItem[]
  className?: string
}

export function RouterTabs({ items, className }: RouterTabsProps) {
  const navigate = useNavigate()
  const location = useLocation()
  const normalizedPath = location.pathname.length > 1 ? location.pathname.replace(/\/+$/, '') : location.pathname

  return (
    <FloatingTabs
      className={clsx(styles.routerTabs, className)}
      items={items.map(item => ({ label: item.label, value: item.to }))}
      onChange={to => {
        if (to === normalizedPath) return
        void navigate(to)
      }}
      value={normalizedPath}
    />
  )
}
