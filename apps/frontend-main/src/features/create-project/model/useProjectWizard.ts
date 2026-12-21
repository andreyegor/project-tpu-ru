import { useForm } from '@tanstack/react-form';
import { calculateProjectDraftProgress, type CreateProjectDto, type ProjectDraftProgress } from '@/entities/project';
import { useEffect, useState, useRef } from 'react';
import { getCurrentCheckpoints } from '@/entities/checkpoint';
import { useMe } from '@/entities/user';
import { useTags } from '@/entities/tag';
import { createProjectSchema, getProjectStepErrors, type CreateProjectFormValues, type StepErrors } from './projectValidation';
import { toCreateProjectDto } from './toCreateProjectDto';

export type CreateProjectForm = ReturnType<typeof useProjectWizard>['form'];
export type { CreateProjectFormValues, StepErrors } from './projectValidation';

const TOTAL_STEPS = 5;

interface UseProjectWizardProps {
  onSubmit: (values: CreateProjectDto) => void | Promise<void>;
  defaultValues?: Partial<CreateProjectFormValues> & {
    currentStep?: number;
    highestStep?: number;
    progress?: ProjectDraftProgress;
  };
  /** Значения черновика для явного восстановления. */
  restoreValues?: (Partial<CreateProjectFormValues> & {
    currentStep?: number;
    highestStep?: number;
    progress?: ProjectDraftProgress;
  }) | null;
  isDraftLoading?: boolean;
}

const STUDY_DEFAULTS = {
  type: 'Study',
  // Владелец — создающий куратор, не константа: захардкоженный «1» был
  // мёртвой валидацией сфабрикованного ID.
  ownerId: 0,
  partnerId: '',
  checkpoints: '',
  customCheckpoints: [],
  meta: { title: '', description: '' },
  roles: [],
  primaryTag: '',
  tags: [],
  links: [],
  prdMeta: {
    prerequisites: '',
    projectGoal: '',
    keyFunctionality: ['', ''],
  },
  extraFieldsForAll: { partnerName: '', primaryTagName: '', tags: [] },
} as CreateProjectFormValues;

export const useProjectWizard = ({ onSubmit, defaultValues, restoreValues, isDraftLoading }: UseProjectWizardProps) => {
  const { data: me } = useMe();
  const { data: tagGroups = [], isPending: tagsPending } = useTags();
  const tagsReady = tagGroups.some(group => group.tags.length > 0);

  const initialSource = defaultValues ?? restoreValues ?? null;
  const initialStep = (typeof initialSource?.currentStep === 'number' && initialSource.currentStep >= 1)
    ? initialSource.currentStep
    : 1;
  const initialHighest = (typeof initialSource?.highestStep === 'number' && initialSource.highestStep >= 1)
    ? initialSource.highestStep
    : 1;

  const [currentStep, setCurrentStep] = useState(initialStep);
  const [highestStep, setHighestStep] = useState(initialHighest);
  const [stepErrors, setStepErrors] = useState<StepErrors>({});
  const [blinkFields, setBlinkFields] = useState<string[]>([]);
  const hasRestoredRef = useRef(false);

  // Create stable defaultValues ref to prevent formApi.update from clobbering restored state on re-renders
  const stableDefaultValuesRef = useRef<CreateProjectFormValues | null>(null);
  if (!stableDefaultValuesRef.current) {
    const src = defaultValues ?? restoreValues ?? {};
    const { currentStep: _c, highestStep: _h, progress: _p, ...fields } = src;
    stableDefaultValuesRef.current = {
      ...STUDY_DEFAULTS,
      ownerId: me ? Number(me.id) : 0,
      ...fields,
      meta: {
        ...STUDY_DEFAULTS.meta,
        ...(fields.meta || {}),
      },
      prdMeta: {
        ...STUDY_DEFAULTS.prdMeta,
        ...(fields.prdMeta || {}),
      },
      extraFieldsForAll: {
        ...STUDY_DEFAULTS.extraFieldsForAll,
        ...(fields.extraFieldsForAll || {}),
      },
    } as CreateProjectFormValues;
  }

  const form = useForm({
    // validatorAdapter: zodValidator(),
    validators: {
      onSubmit: createProjectSchema,
    },
    defaultValues: stableDefaultValuesRef.current,

    onSubmit: async ({ value }) => {
      if (!tagsReady) return;
      // Справочник тегов может обновиться (id удалили) — в payload только существующие.
      // Иначе бэкенд отвечает NOT_FOUND по tag_id на create/update.
      const knownTagIds = new Set(
        tagGroups.flatMap((group) => group.tags.map((tag) => tag.id))
      )
      if (!knownTagIds.has(value.primaryTag)) {
        setCurrentStep(1);
        setStepErrors({ primaryTag: ['Выберите актуальный основной тег'] });
        return;
      }
      await onSubmit(toCreateProjectDto(value, me ? Number(me.id) : 0, knownTagIds));
    },
  });

  // Черновик/редактирование могут хранить tag id, которых уже нет в /tags.
  // Чистим форму, чтобы устаревшие id не уезжали в API и не торчали как «выбранные».
  useEffect(() => {
    if (!tagsReady) return

    const knownTags = tagGroups.flatMap((group) => group.tags)
    const knownIds = new Set(knownTags.map((tag) => tag.id))
    const knownById = new Map(knownTags.map((tag) => [tag.id, tag]))

    const currentPrimary = form.state.values.primaryTag || ''
    const currentTags = form.state.values.tags || []
    const nextPrimary = knownIds.has(currentPrimary) ? currentPrimary : ''
    const nextTags = currentTags.filter((id) => knownIds.has(id) && id !== nextPrimary)

    const primaryChanged = nextPrimary !== currentPrimary
    const tagsChanged =
      nextTags.length !== currentTags.length || nextTags.some((id, i) => id !== currentTags[i])

    if (!primaryChanged && !tagsChanged) return

    if (primaryChanged) {
      form.setFieldValue('primaryTag', nextPrimary)
      form.setFieldValue(
        'extraFieldsForAll.primaryTagName',
        nextPrimary ? knownById.get(nextPrimary)?.name || '' : ''
      )
    }
    if (tagsChanged) {
      form.setFieldValue('tags', nextTags)
      form.setFieldValue(
        'extraFieldsForAll.tags',
        nextTags.map((id) => knownById.get(id)?.name || id)
      )
    }
  }, [tagGroups, tagsReady, form])

  useEffect(() => {
    if (!restoreValues || hasRestoredRef.current) {
      return;
    }

    hasRestoredRef.current = true;

    const {
      currentStep: savedStep,
      highestStep: savedHighest,
      progress: _progress,
      ...formValues
    } = restoreValues as Record<string, any>;

    const merged = {
      ...STUDY_DEFAULTS,
      ownerId: me ? Number(me.id) : 0,
      ...formValues,
      meta: {
        ...STUDY_DEFAULTS.meta,
        ...(formValues.meta || {}),
      },
      prdMeta: {
        ...STUDY_DEFAULTS.prdMeta,
        ...(formValues.prdMeta || {}),
      },
      extraFieldsForAll: {
        ...STUDY_DEFAULTS.extraFieldsForAll,
        ...(formValues.extraFieldsForAll || {}),
      },
    };

    // Update stableDefaultValuesRef and form.options so formApi.update cannot revert it
    stableDefaultValuesRef.current = merged;
    form.options.defaultValues = merged;

    form.reset(merged);

    // Also explicitly set all fields so mounted FieldApi instances update their stores
    Object.entries(merged).forEach(([key, val]) => {
      form.setFieldValue(key as any, val);
    });

    if (typeof savedStep === 'number' && savedStep >= 1) {
      setCurrentStep(savedStep);
    }
    if (typeof savedHighest === 'number' && savedHighest >= 1) {
      setHighestStep(savedHighest);
    }
  }, [restoreValues, form, me]);

  useEffect(() => {
    const fetchDefaultCheckpoints = async () => {
      // Пока загружается черновик, не подставляем дефолтные чекпоинты,
      // иначе setFieldValue спровоцирует перезапись черновика до его восстановления.
      if (isDraftLoading) return;

      try {
        const currentGroup = await getCurrentCheckpoints();
        if (currentGroup?.id) {
          form.setFieldValue('checkpoints', currentGroup.id);
        }
      } catch (e) {
        console.error('Failed to fetch current checkpoints:', e);
      }
    };

    fetchDefaultCheckpoints();
  }, [form, isDraftLoading]);

  useEffect(() => {
    const subscription = form.store.subscribe(() => {
      setStepErrors((prevErrors) => {
        if (Object.keys(prevErrors).length === 0) return prevErrors;

        const newErrors = getProjectStepErrors(currentStep, form.state.values);

        let hasChanges = false;
        const nextErrors = { ...prevErrors };

        for (const key of Object.keys(prevErrors)) {
          if (!newErrors[key]) {
            delete nextErrors[key];
            hasChanges = true;
          } else if (JSON.stringify(prevErrors[key]) !== JSON.stringify(newErrors[key])) {
            nextErrors[key] = newErrors[key];
            hasChanges = true;
          }
        }

        return hasChanges ? nextErrors : prevErrors;
      });
    });

    return () => {
      // @ts-ignore - store subscription cleanup
      // @ts-ignore
      if (typeof subscription === 'function') subscription();
      // @ts-ignore
      else if (subscription?.unsubscribe) subscription.unsubscribe();
    };
  }, [form.store, currentStep]);

  const validateCurrentStep = (): boolean => {
    const errors = getProjectStepErrors(currentStep, form.state.values);
    setStepErrors(errors);
    return Object.keys(errors).length === 0;
  };

  const nextStep = () => {
    const isValid = validateCurrentStep();

    if (!isValid) return;
    setHighestStep((prev) => Math.max(prev, currentStep + 1));
    setCurrentStep((s) => Math.min(s + 1, TOTAL_STEPS));
  };

  const prevStep = () => {
    setStepErrors({});
    setCurrentStep((s) => Math.max(s - 1, 1));
  };

  const setStep = (step: number) => {
    if (step > highestStep) return;

    if (step > currentStep) {
      if (!validateCurrentStep()) return;
    }

    setCurrentStep(step);
  };

  const calculateProgress = (values?: Partial<CreateProjectFormValues>) =>
    calculateProjectDraftProgress(values || form.state.values);

  const getProgress = () => calculateProgress();

  return {
    form,
    tagsReady,
    tagsPending,
    currentStep,
    stepErrors,
    highestStep,
    nextStep,
    prevStep,
    setStep,
    blinkFields,
    setBlinkFields,
    progress: getProgress(),
    getProgress,
    calculateProgress,
  };
};
