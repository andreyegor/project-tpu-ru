import { USER_CAPABILITIES, hasCapability, useMe, type UserCapability } from '@/entities/user'
import { ROUTES, VerticalTabs, type TabProps } from '@/shared'

const tabs: Array<TabProps & { capability: UserCapability }> = [
  { name: 'Теги', to: ROUTES.SETTINGS.TAGS, capability: USER_CAPABILITIES.CanEditTags },
  { name: 'Партнёры', to: ROUTES.SETTINGS.PARTNERS, capability: USER_CAPABILITIES.CanManagePartners },
  { name: 'Чекпоинты', to: ROUTES.SETTINGS.CHECKPOINTS, capability: USER_CAPABILITIES.CanEditCheckpoints },
  { name: 'Платформы', to: ROUTES.SETTINGS.PLATFORMS, capability: USER_CAPABILITIES.CanEditPlatforms },
  { name: 'Жалобы', to: ROUTES.SETTINGS.COMPLAINTS, capability: USER_CAPABILITIES.CanManageUserComplaints }
]

export function SettingsTabs() {
  const { data: user } = useMe()
  const visibleTabs = tabs
    .filter(tab => hasCapability(user, tab.capability))
    .map(({ name, to }) => ({ name, to }))

  return <VerticalTabs items={visibleTabs} />
}
