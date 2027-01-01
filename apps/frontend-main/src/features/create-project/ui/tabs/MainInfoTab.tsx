import { useState } from 'react';
import { useSearchUsers } from '@/entities/user';
import { useDebounce } from '@/shared/lib';
import { SmallSearchField } from '@/shared/ui/small-search-field';
import type { CreateProjectForm, StepErrors } from '../../model/useProjectWizard';
import { BigTextFieldForm, SmallTextFieldForm } from '@/shared/ui/fields/text-field';
import { DropDownList } from '@/shared/ui/fields/dropdown-list';
import { RadioChip } from '@/shared/ui/fields/radio-chip';
import Cross from '@/shared/ui/icons/cross.svg?react';
import clsx from 'clsx';
import styles from '../ProjectInfoStep.module.css';

import { useTags } from '@/entities/tag';
import { customerKey, getProjectFormatTranslation } from '@/entities/project';

import { InfoTooltip } from "@/shared/ui/info-tooltip";
import { EditProjectType } from '../edit-project-type/EditProjectType';
import {TooltipsText} from "@/shared/constants";

interface TabProps {
  form: CreateProjectForm;
  stepErrors: StepErrors;
  partners: { value: string; verbose: string }[];
  blinkFields: string[];
  onEditType: () => void;
}

export function MainInfoTab({ form, stepErrors, partners, blinkFields, onEditType }: TabProps) {
  const { data: tagGroups = [] } = useTags();

  const allTags = tagGroups.flatMap(group =>
    group.tags.map(t => ({ label: t.name, value: t.id }))
  );
  const knownTagIds = new Set(allTags.map((t) => t.value));

  const getErrorMessage = (error: unknown): string | undefined => {
    if (typeof error === 'string') return error;
    if (error && typeof error === 'object' && 'message' in error) {
      return String(error.message);
    }
    return undefined;
  };

  return (
    <div className={clsx(styles.mainFieldContainer)}>
      <div className={styles.header}>
        <div className={styles.mainInfo}>
          <h5>
            Заполните основную информацию
          </h5>
          <p>
            После этого вы сможете создать проект и перейти к PRD
          </p>
        </div>

        <EditProjectType 
          type={getProjectFormatTranslation(form.state.values.type) || ''} 
          onClick={onEditType}
        />
      </div>


      {/* Название */}
      <div className={styles.block} id="field-meta-title">
        <h4 className={styles.title}>
          Название проекта
          <InfoTooltip
            className={styles.tooltip}
            iconClassName={styles.tooltipIcon}
            title={TooltipsText.nameProjects.title}
            body={
              TooltipsText.nameProjects.body
            }
            size={'large'}
            pointer={'topLeft'}
            type={'bulb'}
          />
        </h4>
        <form.Field name="meta.title">
          {(field) => (
            <SmallTextFieldForm
              title={''}
              value={field.state.value}
              onChange={(e) => field.handleChange(e.target.value)}
              placeholder={"Например: FinTrack — учёт финансов"}
              maxLength={100}
              validError={getErrorMessage(field.state.meta.errors[0]) || stepErrors['meta.title']?.[0]}
              isBlink={blinkFields.includes('Название проекта')}
            />
          )}
        </form.Field>
      </div>


      {/* Описание */}
      <div className={styles.block} id="field-meta-description">
        <h4 className={styles.title}>
          Описание
          <InfoTooltip
            className={styles.tooltip}
            iconClassName={styles.tooltipIcon}
            title={TooltipsText.shortDescriptionProjects.title}
            body={
              TooltipsText.shortDescriptionProjects.body
            }
            size={'large'}
            pointer={'topLeft'}
            type={'bulb'}
          />
        </h4>

        <form.Field name="meta.description">
          {(field) => (
            <BigTextFieldForm
              title={''}
              value={field.state.value}
              onChange={(e) => field.handleChange(e.target.value)}
              placeholder={"Кратко опишите идею проекта, его цель и решаемую задачу"}
              maxLength={500}
              validError={getErrorMessage(field.state.meta.errors[0]) || stepErrors['meta.description']?.[0]}
              isBlink={blinkFields.includes('Описание')}
            />
          )}
        </form.Field>
      </div>


      {/* Основной тег — RadioChip */}
      <form.Field name="primaryTag">
        {(field) => (
          <div className={styles.tagGroup} id="field-primary-tag">
            <span className={styles.tagGroupLabel}>Основной тег</span>
            <div className={styles.chipRow}>
              {allTags.map((tag) => (
                <RadioChip
                  key={tag.value}
                  label={tag.label}
                  name="primaryTag"
                  value={tag.value}
                  checked={field.state.value === tag.value}
                  isBlink={blinkFields.includes('Основной тег')}
                  onChange={() => {
                    field.handleChange(tag.value);
                    form.setFieldValue('extraFieldsForAll.primaryTagName', tag.label);
                    const currentTags = form.state.values.tags || [];
                    if (currentTags.includes(tag.value)) {
                      form.setFieldValue('tags', currentTags.filter(t => t !== tag.value));
                      const currentExtraTags = form.state.values.extraFieldsForAll?.tags || [];
                      form.setFieldValue('extraFieldsForAll.tags', currentExtraTags.filter(t => t !== tag.label));
                    }
                  }}
                />
              ))}
            </div>
            {(field.state.meta.errors.length > 0 || stepErrors['primaryTag']) && (
              <span className={styles.errorText}>
                {getErrorMessage(field.state.meta.errors[0]) || stepErrors['primaryTag']?.[0]}
              </span>
            )}
          </div>
        )}
      </form.Field>

      {/* Дополнительные теги — мульти-выбор плашками */}
      <form.Subscribe selector={(state) => state.values.primaryTag}>
        {(primaryTag) => (
          <form.Field name="tags">
            {(field) => {
              const availableExtraTags = allTags.filter(t => t.value !== primaryTag);
              // Не даём устаревшим id из черновика считаться выбранными
              const selectedIds = (field.state.value || []).filter((id) => knownTagIds.has(id));

              return (
                <div className={styles.tagGroup} id="field-tags">
                  <span className={styles.tagGroupLabel}>Дополнительные теги</span>
                  <div className={styles.tagBadgeRow}>
                    {availableExtraTags.map((tag) => {
                      const isSelected = selectedIds.includes(tag.value);
                      return (
                        <button
                          key={tag.value}
                          type="button"
                          className={clsx(styles.tagBadge, isSelected && styles.tagBadgeActive, blinkFields.includes('Основной тег') && 'blink-1')}
                          onClick={() => {
                            const current = selectedIds;
                            field.handleChange(
                              isSelected
                                ? current.filter((t) => t !== tag.value)
                                : [...current, tag.value],
                            );

                            const currentExtraTags = form.state.values.extraFieldsForAll?.tags || [];
                            const newExtraTags = isSelected
                              ? currentExtraTags.filter(t => t !== tag.label)
                              : [...currentExtraTags, tag.label];
                            form.setFieldValue('extraFieldsForAll.tags', newExtraTags);
                          }}
                        >
                          {tag.label}
                          {isSelected && <Cross className={styles.crossIcon} />}
                        </button>
                      );
                    })}
                  </div>
                  {(field.state.meta.errors.length > 0 || stepErrors['tags']) && (
                    <span className={styles.errorText}>
                      {getErrorMessage(field.state.meta.errors[0]) || stepErrors['tags']?.[0]}
                    </span>
                  )}
                </div>
              );
            }}
          </form.Field>
        )}
      </form.Subscribe>


      {/* Партнёр */}
      <div id="field-partner">
        <form.Field name="partnerId">
          {(field) => {
            return (
              <CustomerPicker
                partners={partners}
                value={field.state.value}
                name={form.state.values.extraFieldsForAll?.partnerName ?? ''}
                onChange={(id, name) => {
                  field.handleChange(id);
                  form.setFieldValue('extraFieldsForAll.partnerName', name);
                }}
                error={getErrorMessage(field.state.meta.errors[0]) || stepErrors['partnerId']?.[0]}
                isBlink={blinkFields.includes('Заказчик')}
              />
            );
          }}
        </form.Field>
      </div>
    </div>
  );
}

function CustomerPicker({ partners, value, name, onChange, error, isBlink }: {
  partners: TabProps['partners'];
  value: string;
  name: string;
  onChange: (id: string, name: string) => void;
  error?: string;
  isBlink: boolean;
}) {
  const [search, setSearch] = useState('');
  const [searchInternal, setSearchInternal] = useState(false);
  const internal = value ? value.startsWith('user:') : searchInternal;
  const query = useDebounce(search.trim(), 300);
  const { data, isLoading, isError } = useSearchUsers(query, { enabled: internal && Boolean(query) });
  const users = query && query === search.trim() ? data?.users ?? [] : [];
  const options = internal
    ? users.map(user => ({
        value: customerKey({ id: user.id, userPartnerId: Number(user.id) }),
        verbose: user.meta.name + ' · №' + user.id,
        name: user.meta.name,
      }))
    : partners.map(p => ({ ...p, name: p.verbose }));
  const selected = options.find(p => p.value === value)?.verbose
    ?? (internal && value ? name + ' · №' + value.slice(5) : undefined);

  return (
    <>
      {['Организация', 'Пользователь ТПУ'].map((label, index) => (
        <RadioChip
          key={label}
          label={label}
          name="customerType"
          value={label}
          checked={internal === (index === 1)}
          onChange={() => {
            setSearchInternal(index === 1);
            setSearch('');
            onChange('', '');
          }}
        />
      ))}
      {internal && (
        <>
          <SmallSearchField placeholder="Поиск по ФИО" value={search} onChange={e => setSearch(e.target.value)} />
          {search.trim() && (
            <p role="status">
              {isLoading || query !== search.trim() ? 'Поиск…' : isError ? 'Не удалось загрузить пользователей'
                : users.length === 0 ? 'Пользователи не найдены' : ''}
            </p>
          )}
        </>
      )}
      <DropDownList
        label="Заказчик"
        options={options.map(p => p.verbose)}
        value={selected}
        onChange={verbose => {
          const option = options.find(p => p.verbose === verbose);
          onChange(option?.value ?? '', option?.name ?? '');
        }}
        placeholder="Выберите заказчика"
        error={error}
        isBlink={isBlink}
      />
    </>
  );
}
