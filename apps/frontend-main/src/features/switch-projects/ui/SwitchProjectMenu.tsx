import { useLocation } from 'react-router-dom'
import { ROUTES } from '@/shared/config'
import { RouterTabs, type TabItem } from '@/shared/ui/router-tabs'

const PROJECT_TABS: TabItem[] = [
  { label: 'В наборе', to: ROUTES.PROJECTS.RECRUITMENT },
  { label: 'В работе', to: ROUTES.PROJECTS.IN_PROGRESS }
]

export const SwitchProjectMenu = () => {
  const location = useLocation()
  const normalizedPath = location.pathname.length > 1 ? location.pathname.replace(/\/+$/, '') : location.pathname

  if (
    !normalizedPath.startsWith(ROUTES.PROJECTS.BASE) ||
    normalizedPath.startsWith(ROUTES.PROJECTS.CREATE)
  ) {
    return null
  }

  return <RouterTabs items={PROJECT_TABS} />
}