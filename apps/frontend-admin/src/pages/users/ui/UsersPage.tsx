import styles from './UsersPage.module.css'
import { QuickActionsUsers } from '@/widgets/quick-actions'
import { UsersList } from '@/widgets/users-list'
import { USER_CAPABILITIES, hasCapability, useMe } from '@/entities/user'

export const UsersPage = () => {
  const { data: me } = useMe()
  const canManageRoles = hasCapability(me, USER_CAPABILITIES.CanManageRoles)

  return (
    <main className={styles.mainContainer}>
      <h2 className={styles.usersTitle}>Пользователи</h2>
      <div className={styles.content}>
        <UsersList />
        {canManageRoles && (
          <aside className={styles.quickSide}>
            <QuickActionsUsers />
          </aside>
        )}
      </div>
    </main>
  )
}
