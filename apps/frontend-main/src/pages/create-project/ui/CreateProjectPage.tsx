import { isAxiosError } from 'axios';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useMediaQuery } from 'usehooks-ts';
import styles from './CreateProjectPage.module.css';
import { toDraftSavePayload } from '../model/toDraftSavePayload';
import BackIcon from '@/shared/ui/icons/back.svg?react';
import { CreateProjectCard } from './project-type-card/CreateProjectCard';
import {
  CreateProjectProgressWidget,
  ProjectInfoStep,
  useProjectWizard,
  mapProjectToDraftValues,
  buildUpdateProjectPayload,
  type CreateProjectFormValues,
} from '@/features/create-project';
import {
  getProjectFormatTranslation,
  useCreateProject,
  useDeleteDraft,
  useProjectDetails,
  useProjectDraft,
  useProjectReview,
  useSaveDraft,
  useSetProjectStatus,
  useUpdateProject,
  type CreateProjectRequestType,
  type PrdMeta,
  type ProjectCardData,
  type ProjectDraftProgress,
} from '@/entities/project';

import { usePartners } from '@/entities/partner';
import { getSaveStatus, type StatusType } from './save-status/getSaveStatus';
import { BackLink } from '@/shared/ui/back-link';
import { DesktopOnlyStub } from '@/shared/ui/desktop-only-stub';
import { MOBILE_BREAKPOINT } from '@/shared/lib';
import { ROUTES } from '@/shared/config';
import { canCreateProjects, useMe } from "@/entities/user";

const getApiErrorCode = (error: unknown): string | undefined => {
  if (!isAxiosError(error)) return undefined;
  return (error.response?.data as { code?: string } | undefined)?.code;
};

const getEditErrorMessage = (error: unknown): string => {
  const code = getApiErrorCode(error);
  if (code === 'FORBIDDEN_EDIT_FIELD') {
    return 'Некоторые изменённые поля недоступны для редактирования вашей ролью. Отмените лишние правки и повторите сохранение.';
  }
  if (code === 'INSUFFICIENT_PERMISSIONS' || (isAxiosError(error) && error.response?.status === 403)) {
    return 'Недостаточно прав для сохранения изменений в этом проекте.';
  }
  return 'Не удалось сохранить изменения проекта. Попробуйте ещё раз.';
};

const getCreateErrorMessage = (error: unknown): string => {
  const code = getApiErrorCode(error);
  if (code === 'INSUFFICIENT_PERMISSIONS' || (isAxiosError(error) && error.response?.status === 403)) {
    return 'Недостаточно прав для создания проекта. Черновик сохранён — обратитесь к администратору.';
  }
  return 'Не удалось отправить проект на модерацию. Черновик сохранён — попробуйте ещё раз.';
};

type PageStep = 'type-select' | 'fill';

const AUTOSAVE_DELAY_MS = 3000;

interface CreateProjectWizardFormProps {
  isDraftMode: boolean;
  initialDraft: (Partial<CreateProjectFormValues> & {
    currentStep?: number;
    highestStep?: number;
    progress?: ProjectDraftProgress;
  }) | null;
  restoreValues?: (Partial<CreateProjectFormValues> & {
    currentStep?: number;
    highestStep?: number;
    progress?: ProjectDraftProgress;
  }) | null;
  isDraftLoading?: boolean;
  editProjectId?: string | null;
  editOriginalProject?: ProjectCardData | null;
  editOriginalRoles?: { roleId: string; roleTypeId?: string }[];
  hasCreatePermission?: boolean;
}

function CreateProjectWizardForm({
  isDraftMode,
  initialDraft,
  restoreValues,
  isDraftLoading,
  editProjectId,
  editOriginalProject,
  editOriginalRoles,
  hasCreatePermission = true,
}: CreateProjectWizardFormProps) {
  const navigate = useNavigate();
  const initialType = (initialDraft?.type as CreateProjectRequestType) || 'Study';

  const [pageStep, setPageStep] = useState<PageStep>(isDraftMode ? 'fill' : 'type-select');
  const [selectedType, setSelectedType] = useState<CreateProjectRequestType>(initialType);
  const [saveStatus, setSaveStatus] = useState<StatusType | 'idle'>('idle');
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [submitNotice, setSubmitNotice] = useState<string | null>(null);
  const [savedForResubmit, setSavedForResubmit] = useState(false);
  const savedForResubmitRef = useRef(false);

  const updateSavedForResubmit = useCallback((value: boolean) => {
    savedForResubmitRef.current = value;
    setSavedForResubmit(value);
  }, []);

  const { mutate: saveDraft } = useSaveDraft();
  const { mutate: deleteDraftMutation } = useDeleteDraft();

  const { data: partnersList = [] } = usePartners();
  const mappedPartners = partnersList.map(p => ({ value: p.id, verbose: p.name }));

  const { mutate: createProject, isPending: isCreatePending } = useCreateProject();
  const { mutate: updateProject, isPending: isUpdatePending } = useUpdateProject();
  const { mutate: setProjectStatus, isPending: isStatusPending } = useSetProjectStatus();
  const isPending = isCreatePending || isUpdatePending || isStatusPending;
  const { data: review, isLoading: isReviewLoading } = useProjectReview(editProjectId ?? '', Boolean(editProjectId));

  // --- Auto-save logic ---
  const autoSaveTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const previousValuesRef = useRef<string>('');
  const saveStatusRef = useRef<StatusType | 'idle'>('idle');
  // После publish/delete autosave больше нельзя: cleanup подписки иначе
  // флашит последний payload и воскрешает только что удалённый черновик.
  const draftDiscardedRef = useRef(false);

  const discardDraftAndLeave = useCallback(() => {
    draftDiscardedRef.current = true;
    if (autoSaveTimerRef.current) {
      clearTimeout(autoSaveTimerRef.current);
      autoSaveTimerRef.current = null;
    }
    deleteDraftMutation(undefined, {
      onSettled: () => {
        navigate(-1);
      },
    });
  }, [deleteDraftMutation, navigate]);

  const { form, stepErrors, currentStep, highestStep, nextStep, prevStep, setStep, blinkFields, setBlinkFields } = useProjectWizard({
    defaultValues: initialDraft ?? {
      type: selectedType,
    },
    restoreValues,
    isDraftLoading,
    onSubmit: (values) => {
      setSubmitError(null);
      if (editProjectId && editOriginalProject) {
        const resubmitOnly = () => {
          setProjectStatus({ projectId: editProjectId, status: 'Pending' }, {
            onSuccess: discardDraftAndLeave,
            onError: () => {
              updateSavedForResubmit(true);
              setSubmitNotice('Изменения сохранены.');
              setSubmitError('Изменения сохранены, но повторная отправка на модерацию не удалась. Нажмите кнопку ещё раз, чтобы отправить сохранённую версию.');
            },
          });
        };

        const patchPayload = buildUpdateProjectPayload(values, editOriginalProject, editOriginalRoles ?? []);
        if (savedForResubmitRef.current || Object.keys(patchPayload).length === 0) {
          resubmitOnly();
          return;
        }

        updateProject({
          projectId: editProjectId,
          payload: patchPayload,
        }, {
          onSuccess: () => {
            updateSavedForResubmit(true);
            setSubmitNotice('Изменения сохранены.');
            resubmitOnly();
          },
          onError: (error) => {
            setSubmitNotice(null);
            setSubmitError(getEditErrorMessage(error));
          },
        });
      } else {
        if (!hasCreatePermission) {
          const draftPayload = toDraftSavePayload(form.state.values, currentStep, highestStep);
          saveDraft(draftPayload, {
            onSettled: () => {
              setSubmitError('Недостаточно прав для создания проекта. Черновик сохранён.');
            },
          });
          return;
        }

        createProject(values, {
          onSuccess: discardDraftAndLeave,
          onError: (error) => {
            const draftPayload = toDraftSavePayload(form.state.values, currentStep, highestStep);
            saveDraft(draftPayload, {
              onSettled: () => {
                setSubmitError(getCreateErrorMessage(error));
              },
            });
          },
        });
      }
    },
  });

  // Initialize previousValuesRef on mount with initial draft payload
  useEffect(() => {
    const initialPayload = toDraftSavePayload(form.state.values, currentStep, highestStep);
    previousValuesRef.current = JSON.stringify(initialPayload);
  }, []);

  useEffect(() => {
    saveStatusRef.current = saveStatus;
  }, [saveStatus]);

  const latestDataRef = useRef({ form, currentStep, highestStep });
  useEffect(() => {
    latestDataRef.current = { form, currentStep, highestStep };
  }, [form, currentStep, highestStep]);

  const performAutoSave = useCallback(() => {
    if (draftDiscardedRef.current) return;

    const { form: curForm, currentStep: curStep, highestStep: curHighest } = latestDataRef.current;

    const draftPayload = toDraftSavePayload(curForm.state.values, curStep, curHighest);
    const serialized = JSON.stringify(draftPayload);

    // Skip save if nothing changed
    if (serialized === previousValuesRef.current) return;

    setSaveStatus('save');

    saveDraft(draftPayload, {
      onSuccess: () => {
        if (draftDiscardedRef.current) return;
        previousValuesRef.current = serialized;
        setSaveStatus('saving');
        // Reset to idle after 2 seconds
        setTimeout(() => setSaveStatus('idle'), 2000);
      },
      onError: (error) => {
        if (draftDiscardedRef.current) return;
        // Прошлый payload не считаем сохранённым — иначе retry ниже
        // увидит «ничего не изменилось» и не отправит ничего.
        previousValuesRef.current = '';
        // Check if it's a network error
        if (error && 'code' in error && (error as { code?: string }).code === 'ERR_NETWORK') {
          setSaveStatus('errorNetwork');
        } else {
          setSaveStatus('failed');
          // Retry after 5 seconds
          setTimeout(() => performAutoSave(), 5000);
        }
      },
    });
  }, [saveDraft]);

  // Subscribe to form changes for auto-save (only in fill mode)
  useEffect(() => {
    if (pageStep !== 'fill') return;

    const subscription = form.store.subscribe(() => {
      if (savedForResubmitRef.current) {
        updateSavedForResubmit(false);
        setSubmitNotice(null);
      }
      if (draftDiscardedRef.current) return;
      // Clear previous timer
      if (autoSaveTimerRef.current) {
        clearTimeout(autoSaveTimerRef.current);
      }

      // Set new debounce timer
      autoSaveTimerRef.current = setTimeout(() => {
        performAutoSave();
      }, AUTOSAVE_DELAY_MS);
    });

    return () => {
      if (autoSaveTimerRef.current) {
        clearTimeout(autoSaveTimerRef.current);
        autoSaveTimerRef.current = null;
        // Незавершённый debounce не выбрасываем: флашим последнее изменение.
        // После publish/delete флашить нельзя — иначе черновик воскреснет.
        if (!draftDiscardedRef.current) {
          performAutoSave();
        }
      }
      if (typeof subscription === 'function') {
        (subscription as () => void)();
      } else if (subscription && typeof (subscription as { unsubscribe?: () => void }).unsubscribe === 'function') {
        subscription.unsubscribe();
      }
    };
  }, [pageStep, form.store, performAutoSave, updateSavedForResubmit]);

  // Save on step change
  useEffect(() => {
    if (pageStep !== 'fill' || draftDiscardedRef.current) return;

    if (autoSaveTimerRef.current) {
      clearTimeout(autoSaveTimerRef.current);
    }

    autoSaveTimerRef.current = setTimeout(() => {
      performAutoSave();
    }, AUTOSAVE_DELAY_MS);
  }, [currentStep, highestStep, pageStep, performAutoSave]);

  // F5/закрытие вкладки: если автосейв падал, последние правки существуют
  // только в памяти — просим браузер показать диалог «есть несохранённые изменения»
  useEffect(() => {
    const handleBeforeUnload = (e: BeforeUnloadEvent) => {
      if (saveStatusRef.current === 'failed' || saveStatusRef.current === 'errorNetwork') {
        e.preventDefault();
      }
    };
    window.addEventListener('beforeunload', handleBeforeUnload);
    return () => window.removeEventListener('beforeunload', handleBeforeUnload);
  }, []);

  // Scroll to top on step change
  useEffect(() => {
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }, [pageStep, currentStep]);

  // Выбор типа и переход к форме
  const handleTypeSelect = (type: CreateProjectRequestType) => {
    setSelectedType(type);
    form.setFieldValue('type', type);

    // Мерджим, а не заменяем: переход Study → Case → Study не должен стирать
    // поля, специфичные для типа (productVision, businessMetrics и т.д.).
    // Zod-union всё равно читает только поля своего типа.
    const currentPrdMeta = (form.state.values.prdMeta as Partial<PrdMeta>) || {};
    const basePrdMeta = {
      prerequisites: currentPrdMeta.prerequisites ?? '',
      projectGoal: currentPrdMeta.projectGoal ?? '',
      keyFunctionality: currentPrdMeta.keyFunctionality ?? ['', ''],
      audience: currentPrdMeta.audience ?? [{ title: '', description: '', minAge: 18, maxAge: 35 }],
      functional: currentPrdMeta.functional ?? ['', ''],
      problemStatement: currentPrdMeta.problemStatement ?? '',
      productVision: currentPrdMeta.productVision ?? '',
      businessGoal: currentPrdMeta.businessGoal ?? '',
      nonFunctional: currentPrdMeta.nonFunctional ?? ['', ''],
      businessMetrics: currentPrdMeta.businessMetrics ?? ['', ''],
      projectPlan: currentPrdMeta.projectPlan ?? ['', ''],
    };

    if (type === 'Study') {
      form.setFieldValue('prdMeta', {
        prerequisites: basePrdMeta.prerequisites,
        projectGoal: basePrdMeta.projectGoal,
        keyFunctionality: basePrdMeta.keyFunctionality,
      });
    } else if (type === 'Case') {
      form.setFieldValue('prdMeta', {
        prerequisites: basePrdMeta.prerequisites,
        projectGoal: basePrdMeta.projectGoal,
        audience: basePrdMeta.audience,
        functional: basePrdMeta.functional,
        problemStatement: basePrdMeta.problemStatement,
      });
    } else {
      form.setFieldValue('prdMeta', basePrdMeta);
    }
    setStep(1);
    setPageStep('fill');
  };

  const handleSaveDraft = () => {
    const draftPayload = toDraftSavePayload(form.state.values, currentStep, highestStep);
    saveDraft(draftPayload, {
      onSuccess: () => { void navigate(-1); },
    });
  };

  const handleSubmit = () => {
    form.handleSubmit();
  };

  if (pageStep === 'type-select') {
    return (
      <div className={styles.mainContent}>
        <BackLink fallback={ROUTES.MAIN} className={styles.headerLeft} />

        <h1 className={styles.title}>{editProjectId ? 'Редактирование проекта' : 'Новый проект'}</h1>

        <section className={styles.body}>
          <div className={styles.description}>
            <p>Выберите тип проекта</p>
            <p>
              От выбранного типа зависит состав полей и PRD. В дальнейшем тип проекта можно будет
              изменить при необходимости
            </p>
          </div>

          <div className={styles.projectList}>
            <CreateProjectCard type="Study" onClick={() => handleTypeSelect('Study')} />
            <CreateProjectCard type="Case" onClick={() => handleTypeSelect('Case')} />
            <CreateProjectCard type="Real" onClick={() => handleTypeSelect('Real')} />
          </div>
        </section>
      </div>
    );
  }

  const typeLabel = getProjectFormatTranslation(selectedType);

  return (
    <div className={styles.formPageWrapper}>
      <div className={styles.mainContent}>
        <div
          className={styles.headerLeft}
          onClick={() => {
            if (editProjectId) {
              navigate(-1);
            } else {
              setPageStep('type-select');
            }
          }}
        >
          <BackIcon />
          {/* Шаг мастера, а не страница, поэтому мимо словаря — но подпись
              по тому же правилу: стрелка плюс название, куда ведёт. */}
          <p>{editProjectId ? 'Моя платформа' : 'Выбор типа проекта'}</p>
        </div>

        <h1 className={styles.title}>{editProjectId ? 'Редактирование проекта' : 'Новый проект'} — «{typeLabel}»</h1>

        <section className={styles.saveStatusContainer}>
          {saveStatus !== 'idle' && getSaveStatus(saveStatus)}
        </section>

        <section className={styles.progressBlock}>
          <CreateProjectProgressWidget
            form={form}
            onStepClick={(index) => {
              if (index === 0) {
                setPageStep('type-select');
              } else {
                setStep(index);
              }
            }}
          />
        </section>

        <section className={styles.body}>
          <ProjectInfoStep
            form={form}
            onEditType={() => setPageStep('type-select')}
            stepErrors={stepErrors}
            isPending={isPending}
            onSubmit={handleSubmit}
            onSaveDraft={handleSaveDraft}
            isEditMode={Boolean(editProjectId)}
            canSubmit={Boolean(editProjectId) || hasCreatePermission}
            submitLabel={savedForResubmit && submitError ? 'Отправить повторно' : undefined}
            submitError={
              submitError ??
              (!editProjectId && !hasCreatePermission
                ? 'У вас нет права на создание проектов. Вы можете сохранить черновик, но отправка на модерацию недоступна.'
                : null)
            }
            submitNotice={submitNotice}
            review={review}
            isReviewLoading={isReviewLoading}
            partners={mappedPartners}
            currentStep={currentStep}
            nextStep={nextStep}
            prevStep={prevStep}
            setStep={setStep}
            blinkFields={blinkFields}
            setBlinkFields={setBlinkFields}
          />
        </section>
      </div>
    </div>
  );
}

import { CreateProjectSkeleton } from './CreateProjectSkeleton';

export function CreateProjectPage() {
  const { data: me, isLoading: isMeLoading } = useMe();
  const [searchParams] = useSearchParams();
  const isDraftMode = searchParams.get('draft') === 'true';
  const editProjectId = searchParams.get('projectId');
  const isMobile = useMediaQuery(`(max-width: ${MOBILE_BREAKPOINT - 1}px)`);

  const isDraftNeeded = isDraftMode && !editProjectId;
  const { data: draftData, isLoading: isDraftLoading } = useProjectDraft(isDraftNeeded);
  const { data: projectData, isLoading: isProjectLoading, isError: isProjectError } = useProjectDetails(editProjectId ?? '');

  // Мобильным страница не показывается: конструктор слишком тяжёл для узкого
  // экрана. Заглушка по макету — после всех хуков, чтобы не ломать rules of hooks.
  if (isMobile) {
    return <DesktopOnlyStub />;
  }

  if (isMeLoading) {
    return <CreateProjectSkeleton />;
  }

  const hasCreatePermission = canCreateProjects(me);
  const canAccessWizard = editProjectId ? Boolean(me?.id) : hasCreatePermission;

  if (!canAccessWizard) {
    return (
      <div className={styles.formPageWrapper}>
        <div className={styles.mainContent}>
          <BackLink fallback={ROUTES.MAIN} className={styles.headerLeft} />
          <h1 className={styles.title}>Недостаточно прав</h1>
          <p style={{ padding: '24px 16px', color: 'var(--color-gray-600)' }}>
            У вашей учётной записи нет права на создание проектов. Если доступ нужен для работы, обратитесь к администратору.
          </p>
        </div>
      </div>
    );
  }

  if (editProjectId && isProjectLoading) {
    return <CreateProjectSkeleton title="Редактирование проекта" />;
  }

  if (editProjectId && (isProjectError || !projectData)) {
    return (
      <div className={styles.formPageWrapper}>
        <div className={styles.mainContent}>
          <BackLink fallback={ROUTES.MAIN} className={styles.headerLeft} />
          <h1 className={styles.title}>Редактирование проекта</h1>
          <p style={{ padding: '24px 16px', color: 'var(--color-gray-600)' }}>Проект не найден</p>
        </div>
      </div>
    );
  }

  if (isDraftNeeded && isDraftLoading) {
    return <CreateProjectSkeleton title="Новый проект" />;
  }

  const draftPayload = isDraftMode && !editProjectId && draftData?.data
    ? (draftData.data as Partial<CreateProjectFormValues> & {
        currentStep?: number;
        highestStep?: number;
        progress?: ProjectDraftProgress;
      })
    : null;

  const restoreValues = editProjectId && projectData ? mapProjectToDraftValues(projectData) : null;

  return (
    <CreateProjectWizardForm
      key={editProjectId ?? (isDraftMode ? 'draft' : 'new')}
      isDraftMode={Boolean(editProjectId) || isDraftMode}
      initialDraft={draftPayload}
      restoreValues={restoreValues}
      isDraftLoading={editProjectId ? isProjectLoading : isDraftLoading}
      editProjectId={editProjectId}
      editOriginalProject={projectData ?? null}
      editOriginalRoles={projectData?.roles ?? []}
      hasCreatePermission={hasCreatePermission}
    />
  );
}
