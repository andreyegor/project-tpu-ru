import { useParams } from 'react-router-dom'
import styles from './UserPage.module.css'
import { UserProjectsList } from '@/widgets/user-projects-list'
import { UserProfileInfo } from '@/widgets/user-profile-info'
import { UserRolesManager } from '@/widgets/user-roles-manager'
import { USER_CAPABILITIES, hasCapability, useMe } from '@/entities/user'

export const UserPage = () => {
  const { id } = useParams()
  const { data: me } = useMe()
  const canManageRoles = hasCapability(me, USER_CAPABILITIES.CanManageRoles)

  if (!id) return <h1>Произошла ошибка :P</h1>

  return (
    <main className={styles.main}>
      <h2>Страница пользователя</h2>
      <div className={styles.container}>
        {canManageRoles && (
          <div className={styles.side}>
            <UserRolesManager userId={id} />
          </div>
        )}
        <div className={styles.info}>
          <UserProfileInfo userId={id} />
          <UserProjectsList userId={id} />
        </div>
      </div>
    </main>
  )
}
