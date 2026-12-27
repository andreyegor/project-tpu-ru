import { useState } from 'react'
import styles from './UserRolesUpdateForm.module.css'
import { useRemoveUserRole, useSetUserRole } from '../api/mutations'
import { ROLES_TRANSLATIONS, useUserById } from '@/entities/user'
import { ConfirmModal } from '@/shared'

interface UserRolesUpdateFormProps {
  userId: string
}

type AssignableRoleType = 'Admin' | 'Moderator' | 'Mentor'

type ChangingRole = {
  role: AssignableRoleType
  isActive: boolean
}

const ASSIGNABLE_ROLES: readonly AssignableRoleType[] = ['Admin', 'Moderator', 'Mentor']

export function UserRolesUpdateForm({ userId }: UserRolesUpdateFormProps) {
  const { data: user, isError } = useUserById(userId)

  const { mutate: setRoleMutate, isPending: isSetPending } = useSetUserRole()
  const { mutate: removeRoleMutate, isPending: isRemovePending } = useRemoveUserRole()

  const [changingRole, setChangingRole] = useState<ChangingRole | null>(null)

  if (isError || !user) return <h2>Произошла ошибка :P</h2>

  const hasStudentRole = user.roles.some(r => r.type === 'Student')

  const handleConfirm = () => {
    if (!changingRole) return
    const { role, isActive } = changingRole

    if (isActive) {
      removeRoleMutate(
        { userId, type: role },
        { onSettled: () => setChangingRole(null) }
      )
      return
    }

    setRoleMutate(
      { userId, type: role, payload: {} },
      { onSettled: () => setChangingRole(null) }
    )
  }

  const roleItems = ASSIGNABLE_ROLES.map(roleType => {
    const isActive = user.roles.some(r => r.type === roleType)
    return (
      <li key={roleType}>
        <button
          type='button'
          className={`${styles.item} ${isActive ? styles.active : ''}`}
          onClick={() => setChangingRole({ role: roleType, isActive })}
          aria-pressed={isActive}
        >
          <span className={styles.radio} aria-hidden />
          <span className={styles.label}>{ROLES_TRANSLATIONS[roleType]}</span>
        </button>
      </li>
    )
  })

  const confirmText = changingRole
    ? changingRole.isActive
      ? `Снять роль «${ROLES_TRANSLATIONS[changingRole.role]}»?`
      : `Назначить роль «${ROLES_TRANSLATIONS[changingRole.role]}»?`
    : undefined

  return (
    <aside className={styles.container}>
      <p className={styles.title}>Роли пользователя</p>
      <ul className={styles.list}>{roleItems}</ul>
      {hasStudentRole && (
        <p className={styles.autoHint}>
          Роль «Студент» управляется системой автоматически и не изменяется вручную.
        </p>
      )}

      <ConfirmModal
        isOpened={changingRole !== null}
        isPending={isSetPending || isRemovePending}
        text={confirmText}
        onSubmit={handleConfirm}
        onReject={() => setChangingRole(null)}
      />
    </aside>
  )
}
