import { useState } from 'react';
import styles from './ProjectRoleCard.module.css';
import type { CreateProjectForm } from '../../../model/useProjectWizard';
import { SkillPicker, type Skill } from '@/entities/skill';
import Cross from '@/shared/ui/icons/cross.svg?react';
import Pencil from '@/shared/ui/icons/pencil.svg?react';
import MoreIcon from '@/shared/ui/icons/more.svg?react';
import CopyIcon from '@/shared/ui/icons/copyCompetency.svg?react';
import DeleteIcon from '@/shared/ui/icons/fillDelete.svg?react';

import {PopupMenu} from "@/shared/ui/popup-menu";
import { Checkbox } from "@/shared/ui/fields/checkbox";

interface ProjectRoleCardProps {
  form: CreateProjectForm;
  index: number;
  globalSkills: Skill[];
  isSkillsLoading?: boolean;
  isSkillsError?: boolean;
  onRetrySkills?: () => void;
  isBlink?: boolean;
}

export function ProjectRoleCard({
  form,
  index,
  globalSkills,
  isSkillsLoading,
  isSkillsError,
  onRetrySkills,
  isBlink,
}: ProjectRoleCardProps) {
  const [popoverOpen, setPopoverOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  
  const isEditing = popoverOpen;


  // const [mockIsPublished, setMockIsPublished] = useState(false);

  // const mockIsPublished = false

  return (
    <form.Field name={`roles[${index}]`} mode="value">
      {(roleField) => {
        const role = roleField.state.value;
        const roleName = role.meta.name || 'Роль';
        
        const roles = form.state.values.roles || [];
        const occurrenceIndex = roles.slice(0, index + 1).filter((r) => r.roleTypeId === role.roleTypeId).length;

        const handleRemoveRole = () => {
          setMenuOpen(false);
          form.removeFieldValue('roles', index);
        };

        const handleDuplicateRole = () => {
          setMenuOpen(false);
          form.insertFieldValue('roles', index + 1, {
            ...roleField.state.value,
            skills: roleField.state.value.skills ? [...roleField.state.value.skills] : []
          });
        };

        return (
          <div className={styles.cardWrapper}>
            <div className={styles.cardHeader}>
              <div className={styles.titleContainer}>
                <h4 className={styles.cardTitle}>
                  {index + 1}. {roleName}
                </h4>
                <form.Field name={`roles[${index}].minPlacesCount`}>
                  {(field) =>
                    field.state.value && field.state.value > 0 ? (
                      <p className={styles.required}>
                        *
                      </p>
                    ) : null
                  }
                </form.Field>
                <p className={styles.occurrenceIndex}>
                  {occurrenceIndex !== 1 && `(${occurrenceIndex})`}
                </p>
              </div>
              <div className={styles.moreMenuContainer}>
                <form.Field name={`roles[${index}].minPlacesCount`}>
                  {(field) => {
                    const isChecked = Boolean(field.state.value && field.state.value > 0);
                    return (
                      <div className={styles.checkboxLabel}>
                        <span
                          onClick={() => {
                            field.handleChange(isChecked ? 0 : 1);
                          }}
                        >
                          Обязательная компетенция
                        </span>
                        <Checkbox
                          checked={isChecked}
                          onChange={(e) => {
                            field.handleChange(e.target.checked ? 1 : 0);
                          }}
                        />
                      </div>
                    );
                  }}
                </form.Field>
                <PopupMenu
                  trigger={<button
                    type="button"
                    className={styles.moreMenuButton}
                    onClick={() => setMenuOpen(!menuOpen)}
                  >
                    <MoreIcon/>
                  </button>}
                >
                  <PopupMenu.Row onClick={handleDuplicateRole} title={'Дублировать компетенцию'}>
                    <CopyIcon/>
                  </PopupMenu.Row>

                  <PopupMenu.Row onClick={handleRemoveRole} title={'Удалить компетенцию'}>
                    <DeleteIcon/>
                  </PopupMenu.Row>
                </PopupMenu>
              </div>
            </div>

            {popoverOpen && (
              <div className={styles.backdrop} onClick={() => setPopoverOpen(false)}/>
            )}

            <div className={styles.cardBody}>
              <div
                className={`${styles.body} ${styles.relativeBody} ${isEditing ? styles.editingBorder : ''} ${isBlink ? 'blink-1' : ''}`}
              >
                <div className={styles.mainContainer}>
                <span className={`${styles.skillsLabel} ${isEditing ? styles.skillsLabelEditing : ''}`}>
                  Требуемые навыки
                </span>

                  <form.Field name={`roles[${index}].skills`} mode="array">
                    {(skillsField) => {
                      const skills = skillsField.state.value || [];

                      const handleAddSkill = (skill: Skill) => {
                        if (!skills.find((s) => s.id === skill.id)) {
                          skillsField.pushValue({ id: skill.id, skillName: skill.name });
                        }
                      };

                      const handleRemoveSkill = (id: string) => {
                        skillsField.handleChange(skills.filter((s) => s.id !== id));
                      };

                      return (
                        <div className={styles.competenciesContainer}>
                          {
                            skills.map((skill) => (
                              <div key={skill.id} className={`${styles.competency} ${isEditing ? styles.editing : ''}`}>
                                <div className={styles.featContainer}>
                                  {skill.skillName}
                                </div>

                                {isEditing && (
                                  <button
                                    type="button"
                                    onClick={() => handleRemoveSkill(skill.id)}
                                  >
                                    <Cross className={styles.crossIcon} />
                                  </button>
                                )}
                              </div>
                            ))
                          }

                          {popoverOpen && (
                            <SkillPicker
                              skills={globalSkills.filter(g => g.roleTypeId === role.roleTypeId && !skills.find((s) => s.id === g.id))}
                              onSelect={handleAddSkill}
                              onClose={() => setPopoverOpen(false)}
                              totalForCompetency={globalSkills.filter(g => g.roleTypeId === role.roleTypeId).length}
                              isLoading={isSkillsLoading}
                              isError={isSkillsError}
                              onRetry={onRetrySkills}
                            />
                          )}

                        </div>
                      );
                    }}
                  </form.Field>
                </div>

                {!isEditing && (
                  <button
                    type="button"
                    className={styles.editButton}
                    onClick={() => setPopoverOpen(true)}
                  >
                    <Pencil className={styles.editIcon}/>
                  </button>
                )}
              </div>

              {/*<div className={clsx(styles.requestBlock, isBlink && 'blink-1')}>*/}
              {/*  <div className={styles.innerContainer}>*/}
              {/*    {!mockIsPublished && (*/}
              {/*        <div className={styles.unpublishContainer}>*/}
              {/*          <p className={styles.fieldText}>Ожидает публикации проекта</p>*/}
              {/*          {*/}
              {/*            !invitedUser && <button*/}
              {/*              className={styles.inviteUserBtn}*/}
              {/*              onClick={() => inviteUser(roleName)}*/}
              {/*            >*/}
              {/*              <AddUserIcon className={styles.inviteIcon} />*/}
              {/*              Пригласить пользователя*/}
              {/*            </button>*/}
              {/*          }*/}
              {/*          {*/}
              {/*            invitedUser &&*/}
              {/*            <div className={styles.invitedInfo}>*/}
              {/*              <p className={styles.invitedName}>*/}
              {/*                <div>*/}
              {/*                  Приглашен:*/}
              {/*                  <span>{invitedUser?.name}</span>*/}
              {/*                </div>*/}
              {/*              </p>*/}
              {/*              <button className={styles.cancelInviteBtn} onClick={() => setInvitedUser(null)}>Отменить</button>*/}
              {/*            </div>*/}
              {/*          }*/}
              
              {/*        </div>*/}
              {/*      )*/}
              {/*    }*/}
              {/*    {*/}
              {/*      mockIsPublished &&*/}
              {/*      <div className={styles.publishedBlock}>*/}
              {/*        {*/}
              {/*          !invitedUser &&*/}
              {/*          <div className={styles.publishedHeader}>*/}
              {/*            <p className={styles.fieldText}>Компетенция свободна</p>*/}
              {/*            <button className={styles.iconBtn} onClick={() => inviteUser(roleName)}>*/}
              {/*              <AddUserIcon className={styles.inviteIconOnly} />*/}
              {/*            </button>*/}
              {/*          </div>*/}
              {/*        }*/}
              {/*        {*/}
              {/*          invitedUser &&*/}
              {/*          <div className={styles.invitedInfo}>*/}
              {/*            <p className={styles.invitedName}>*/}
              {/*              <div>*/}
              {/*                Приглашен:*/}
              {/*                <span>{invitedUser?.name}</span>*/}
              {/*              </div>*/}
              {/*            </p>*/}
              {/*            <button className={styles.cancelInviteBtn} onClick={() => setInvitedUser(null)}>Отменить</button>*/}
              {/*          </div>*/}
              {/*        }*/}
              {/*        <button className={styles.allFeedback}>*/}
              {/*          {*/}
              {/*            'Откликов: 5'*/}
              {/*          }*/}
              {/*        </button>*/}
              {/*      </div>*/}
              {/*    }*/}
              {/*  </div>*/}
              {/*</div>*/}
            </div>
          </div>
        );
      }}
    </form.Field>
  );
}
