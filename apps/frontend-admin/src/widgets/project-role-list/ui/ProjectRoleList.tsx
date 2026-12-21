import styles from './ProjectRoleList.module.css'
import { EditProjectRoleButton, RemoveProjectRoleButton } from '@/features/manage-project-roles'
import { ProjectRoleTypeRow, ProjectRoleTypeRowSkeleton, useProjectRoleTypes } from '@/entities/project-role-type'
import { EmptyState } from '@/shared'

export function ProjectRoleList() {
  const { data: projectRoleTypes = [], isSuccess, isLoading, isError } = useProjectRoleTypes()

  return (
    <div className={styles.container}>
      <div className={styles.list}>
        {isLoading && Array.from({ length: 5 }, (_, i) => <ProjectRoleTypeRowSkeleton key={i} />)}
        {isError && <EmptyState tone='error' title='Не удалось загрузить роли' hint='Обновите страницу или попробуйте позже' />}
        {isSuccess && projectRoleTypes.length === 0 ? (
          <EmptyState title='Ролей пока нет' />
        ) : (
          projectRoleTypes.map(roleType => (
            <ProjectRoleTypeRow roleType={roleType} key={roleType.id}>
              <EditProjectRoleButton roleType={roleType} />
              <RemoveProjectRoleButton roleId={roleType.id} />
            </ProjectRoleTypeRow>
          ))
        )}
      </div>
    </div>
  )
}
