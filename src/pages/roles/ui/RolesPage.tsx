import { useState } from 'react'
import styles from './RolesPage.module.css'
import {
  CreateProjectRoleForm,
  EditProjectRoleButton,
  RemoveProjectRoleButton
} from '@/features/manage-project-roles'
import {
  CreateSkillForm,
  EditSkillButton,
  RemoveSkillButton
} from '@/features/manage-skills'
import { useProjectRoleTypes } from '@/entities/project-role-type'
import { SkillRow, useSkills } from '@/entities/skill'
import { EmptyState, LoadingState } from '@/shared'

export const RolesPage = () => {
  const { data: roleTypes = [], isLoading, isError } = useProjectRoleTypes()
  const [selectedRoleTypeId, setSelectedRoleTypeId] = useState<string | null>(null)
  const selected = selectedRoleTypeId ?? roleTypes[0]?.id ?? null

  const skills = useSkills({
    offset: 0,
    limit: 100,
    roleType: selected || undefined
  })

  const selectedRoleName = selected
    ? roleTypes.find(r => r.id === selected)?.name || selected
    : null

  return (
    <main className={styles.main}>
      <h2>Роли и компетенции</h2>
      <p className={styles.hint}>Справочник проектных компетенций и скиллов</p>

      <div className={styles.grid}>
        <section className={styles.panel}>
          <div className={styles.panelTitle}>Компетенции</div>
          <div className={styles.list}>
            {isLoading && <LoadingState variant='inline' label='Загружаем компетенции...' />}
            {isError && <EmptyState tone='error' title='Не удалось загрузить компетенции' />}
            {!isLoading && !isError && roleTypes.length === 0 ? (
              <EmptyState title='Компетенций пока нет' />
            ) : (
              roleTypes.map(roleType => (
                <div
                  key={roleType.id}
                  className={`${styles.roleItem} ${selected === roleType.id ? styles.roleItemActive : ''}`}
                  onClick={() => setSelectedRoleTypeId(roleType.id)}
                  onKeyDown={e => {
                    if (e.key === 'Enter' || e.key === ' ') setSelectedRoleTypeId(roleType.id)
                  }}
                  role='button'
                  tabIndex={0}
                >
                  <span>{roleType.name}</span>
                  <div className={styles.actions} onClick={e => e.stopPropagation()}>
                    <EditProjectRoleButton roleType={roleType} />
                    <RemoveProjectRoleButton roleId={roleType.id} />
                  </div>
                </div>
              ))
            )}
          </div>
          <div className={styles.forms}>
            <CreateProjectRoleForm />
          </div>
        </section>

        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <span className={styles.panelTitle}>Скиллы</span>
            {selectedRoleName ? (
              <span className={styles.panelSub}>{selectedRoleName}</span>
            ) : null}
          </div>
          <div className={styles.list}>
            {!selected && <EmptyState title='Выберите компетенцию' hint='Чтобы увидеть и настроить её скиллы' />}
            {selected && skills.isLoading && <LoadingState variant='inline' label='Загружаем скиллы...' />}
            {selected && skills.isError && (
              <EmptyState tone='error' title='Не удалось загрузить скиллы' />
            )}
            {selected && skills.isSuccess && (skills.data ?? []).length === 0 ? (
              <EmptyState title='Скиллов нет' />
            ) : null}
            {(skills.data ?? []).map(skill => (
              <SkillRow key={skill.id} skill={skill}>
                <EditSkillButton skill={skill} />
                <RemoveSkillButton skillId={skill.id} />
              </SkillRow>
            ))}
          </div>
          <div className={styles.forms}>
            <CreateSkillForm roleTypeId={selected || undefined} />
          </div>
        </section>
      </div>
    </main>
  )
}
