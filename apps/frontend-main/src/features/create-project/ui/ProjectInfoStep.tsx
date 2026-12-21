import clsx from 'clsx'
import { useStore } from '@tanstack/react-form'
import styles from './ProjectInfoStep.module.css'
import { MainInfoTab } from './tabs/MainInfoTab'
import { PrdTab } from './tabs/PrdTab'
import { RolesTab } from './tabs/RolesTab'
import { DatesTab } from './tabs/DatesTab'
import { AllTab } from './tabs/AllTab'
import type { CreateProjectForm, StepErrors } from '../model/useProjectWizard'
import { ProjectReviewComment } from '@/entities/project'
import { HorizontalTabs, type HorizontalTabItem } from '@/shared/ui/horizontal-tabs'
import { ProjectSkeleton } from '@/shared/ui/skeleton'
import { FilledButton, GreyButton, OutlineButton } from '@/shared/ui/elements/buttons'
import BackIcon from '@/shared/ui/icons/back.svg?react'

type InfoTab = 'main' | 'prd' | 'roles' | 'dates' | 'all'

interface ProjectInfoStepProps {
  form: CreateProjectForm;
  stepErrors: StepErrors;
  isPending: boolean;
  onSubmit: () => void;
  onSaveDraft: () => void;
  isEditMode?: boolean;
  canSubmit?: boolean;
  submitLabel?: string;
  submitError?: string | null;
  submitNotice?: string | null;
  review?: string | undefined;
  isReviewLoading?: boolean;
  partners: { value: string; verbose: string }[];
  currentStep: number;
  nextStep: () => void;
  prevStep: () => void;
  setStep: (step: number) => void;
  blinkFields: string[];
  setBlinkFields: (fields: string[]) => void;
  onEditType: () => void;
}

export function ProjectInfoStep({
  form,
  stepErrors,
  isPending,
  onSubmit,
  onSaveDraft,
  isEditMode,
  canSubmit = true,
  submitLabel,
  submitError,
  submitNotice,
  review,
  isReviewLoading,
  partners,
  currentStep,
  nextStep,
  prevStep,
  setStep,
  blinkFields,
  setBlinkFields,
  onEditType
}: ProjectInfoStepProps) {
  const fieldMeta = useStore(form.store, state => state.fieldMeta)

  const hasTabErrors = (tabKey: InfoTab): boolean => {
    // Собираем все ошибки: из stepErrors (пришедшие из локальной валидации)
    // и из текущих нативных ошибок полей TanStack Form
    const allErrors: Record<string, unknown[]> = { ...stepErrors }

    Object.keys(fieldMeta).forEach(key => {
      const meta = fieldMeta[key as keyof typeof fieldMeta]
      if (meta?.errors?.length) {
        allErrors[key] = meta.errors as unknown[]
      }
    })

    const errorKeys = Object.keys(allErrors).filter(key => allErrors[key]?.length > 0)

    if (tabKey === 'main') {
      return errorKeys.some(k => k.startsWith('meta.') || k === 'primaryTag' || k === 'tags' || k === 'partnerId')
    }
    if (tabKey === 'prd') {
      return errorKeys.some(k => k.startsWith('prdMeta'))
    }
    if (tabKey === 'roles') {
      return errorKeys.some(k => k.startsWith('roles'))
    }
    if (tabKey === 'dates') {
      return errorKeys.some(k => k.startsWith('checkpoints') || k.startsWith('links'))
    }
    return false
  }

  const tabItems: HorizontalTabItem<InfoTab>[] = [
    { value: 'main', label: 'Основная информация', error: hasTabErrors('main') },
    { value: 'prd', label: 'Требования к продукту', error: hasTabErrors('prd') },
    { value: 'roles', label: 'Команда и компетенции', error: hasTabErrors('roles') },
    { value: 'dates', label: 'Дата и ресурсы', error: hasTabErrors('dates') },
    { value: 'all', label: 'Проверка информации', error: hasTabErrors('all') }
  ]

  const activeTab: InfoTab = tabItems[currentStep - 1]?.value || 'main'
  const isFirstStep = currentStep === 1
  const isLastStep = currentStep === tabItems.length

  return (
    <div className={clsx(styles.root)}>
      <HorizontalTabs
        className={styles.nav}
        items={tabItems}
        value={activeTab}
        onChange={(val) => setStep(tabItems.findIndex(t => t.value === val) + 1)}
      />

      <div className={styles.main}>
        {isEditMode && currentStep === tabItems.length && (
          isReviewLoading ? <ProjectSkeleton /> : review && <ProjectReviewComment label="Комментарий от модератора" comment={review} />
        )}
        <div>
          {activeTab === 'main' && <MainInfoTab form={form} stepErrors={stepErrors} partners={partners} blinkFields={blinkFields} onEditType={onEditType} />}
          {activeTab === 'prd' && <PrdTab form={form} stepErrors={stepErrors} blinkFields={blinkFields} />}
          {activeTab === 'roles' && <RolesTab form={form} stepErrors={stepErrors} blinkFields={blinkFields} />}
          {activeTab === 'dates' && <DatesTab form={form} stepErrors={stepErrors} blinkFields={blinkFields}/>}
          {activeTab === 'all' && <AllTab form={form} setStep={setStep} setBlinkFields={setBlinkFields} onEditType={onEditType} />}
        </div>
      </div>

      {(submitNotice || submitError) && (
        <div className={styles.statusBanner} role={submitError ? 'alert' : 'status'}>
          {submitNotice && <p className={styles.noticeText}>{submitNotice}</p>}
          {submitError && <p className={styles.errorText}>{submitError}</p>}
        </div>
      )}

      <div className={styles.buttonBlock}>
        <div>
          {!isFirstStep && (
            <GreyButton
              onClick={prevStep}
              textButton={'К предыдущему шагу'}
            >
              <BackIcon/>
            </GreyButton>
          )}
        </div>

        <div className={styles.rightButtons}>
          {!isEditMode && (
            <GreyButton
              onClick={onSaveDraft}
              textButton={'Сохранить черновик'}
            />
          )}

          {!isLastStep ? (
            <OutlineButton
              onClick={nextStep}
              className={styles.nextButton}
              textButton={'К следующему шагу'}
            />
          ) : (
            <FilledButton
              textButton={isPending ? 'Отправка...' : (submitLabel ?? 'Отправить на модерацию')}
              onClick={onSubmit}
              disabled={isPending || !canSubmit}
            />
          )}
        </div>
      </div>
    </div>
  )
}
