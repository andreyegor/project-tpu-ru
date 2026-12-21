import type { CreateProjectFormValues } from '@/features/create-project'
import { calculateProjectDraftProgress } from '@/entities/project'

export const toDraftSavePayload = (values: Partial<CreateProjectFormValues>, currentStep: number, highestStep: number) => ({
  ...values,
  currentStep,
  highestStep,
  progress: calculateProjectDraftProgress(values),
})
