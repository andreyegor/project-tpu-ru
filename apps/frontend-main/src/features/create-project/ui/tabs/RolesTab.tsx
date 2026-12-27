import styles from "./Tabs.module.css";
import { ProjectRoleCard } from '../components/project-role-card/ProjectRoleCard.tsx';
import type { CreateProjectForm, StepErrors } from '../../model/useProjectWizard';
import { useSkills } from '@/entities/skill';
import { useModalStore } from '@/shared/model';
import { AddOutlineButton } from '@/shared/ui/elements/buttons';
import { EmptyStateBlock } from '@/shared/ui/empty-state-block';

interface TabProps {
  form: CreateProjectForm;
  stepErrors?: StepErrors;
  blinkFields: string[];
}

export function RolesTab({ form, stepErrors, blinkFields }: TabProps) {
  const { openModal } = useModalStore();
  const { data: globalSkills = [], isLoading: isSkillsLoading, isError: isSkillsError, refetch: refetchSkills } = useSkills();

  const handleAddRoleClick = () => {
    const currentRoles = form.state.values.roles || [];

    openModal('COMPETENCY_CHOICE', {
      initialSelectedIds: [...new Set(currentRoles.map(r => r.roleTypeId))],
      onSubmitCallback: (selectedRoles: { id: string, name: string }[]) => {
        const currentRolesForSubmit = form.state.values.roles || [];
        const selectedIds = new Set(selectedRoles.map(r => r.id));

        const keptRoles = currentRolesForSubmit.filter(r => selectedIds.has(r.roleTypeId));

        const existingIds = new Set(currentRolesForSubmit.map(r => r.roleTypeId));
        const brandNewRoles = selectedRoles
          .filter(sr => !existingIds.has(sr.id))
          .map(sr => ({
            roleTypeId: sr.id,
            placesCount: 1,
            minPlacesCount: 0,
            meta: { name: sr.name, description: '' },
            skills: [],
          }));

        form.setFieldValue('roles', [...keptRoles, ...brandNewRoles]);
      }
    });
  };

  return (
    <div className={styles.mainFieldContainer}>
      <div className={styles.mainInfo}>
        <h3>Компетенции проекта</h3>
        <p>
          Открытые компетенции с входящими заявками от участников
        </p>
      </div>
      <div className={styles.errorWrapper}>
        <form.Field name="roles" mode="array">
          {(field) => {
            const roles = field.state.value || [];

            if (roles.length === 0) {
              return (
                <EmptyStateBlock
                  title="Какие специалисты нужны проекту?"
                  description={'Укажите компетенции и навыки, необходимые для успешной реализации ваших задач.'}
                  buttonText="Добавить компетенцию"
                  onAddClick={handleAddRoleClick}
                  errorState={!!stepErrors?.['roles']}
                />
              );
            }

            return (
              <div className={styles.competencyList}>
                {roles.map((_, index) => (
                  <ProjectRoleCard
                    key={index}
                    index={index}
                    form={form}
                    globalSkills={globalSkills}
                    isSkillsLoading={isSkillsLoading}
                    isSkillsError={isSkillsError}
                    onRetrySkills={() => { void refetchSkills(); }}
                    isBlink={blinkFields.includes('Компетенции')}
                  />
                ))}

                <AddOutlineButton
                  text="Добавить компетенцию"
                  onClick={handleAddRoleClick}
                />
              </div>
            );
          }}
        </form.Field>

        {stepErrors?.['roles'] && (
          <p className={styles.errorText}>
            {stepErrors['roles'][0]}
          </p>
        )}
      </div>
    </div>
  );
}

