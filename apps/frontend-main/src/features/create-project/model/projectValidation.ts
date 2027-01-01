import { z } from 'zod'
import { customerIds } from '@/entities/project'
import { PROJECT_LIMITS } from '../config/projectLimits'
import { isSafeExternalUrl } from '@/shared/lib'

const { prd, lists, audience } = PROJECT_LIMITS;

const createProjectRoleSchema = z.object({
  roleTypeId: z.string(),
  placesCount: z.number().min(1, 'Минимум мест должен быть не менее 1'),
  minPlacesCount: z.number().min(0, 'Минимум мест должен быть не менее 0'),
  meta: z.object({
    name: z.string(),
    description: z.string(),
  }),
  skills: z.array(z.object({ id: z.string(), skillName: z.string() })),
}).refine((data) => data.minPlacesCount <= data.placesCount, {
  message: 'Минимум мест не может быть больше максимума мест',
  path: ['minPlacesCount'],
});

const baseProjectSchema = z.object({
  ownerId: z.number().min(1, 'ID владельца обязателен'),
  partnerId: z.string().refine(key => customerIds(key) != null, 'Выберите заказчика'),
  checkpoints: z.string().min(1, 'Базовые ключевые точки обязательны'),
  customCheckpoints: z.array(
    z.object({
      title: z.string().min(1, 'Укажите название'),
      deadline: z.string().min(1, 'Укажите дату и время'),
    })
  ),
  links: z.array(
    z.object({
      platformId: z.string(),
      name: z.string(),
      category: z.string(),
      // `.url()` пропускает javascript:/data: — дополнительно требуем http(s)
      link: z.string().min(1, 'Укажите ссылку').url('Укажите корректную ссылку')
        .refine(isSafeExternalUrl, 'Ссылка должна начинаться с http:// или https://')
    })
  ).refine((links) => ['Repository', 'TaskTracker'].every((category) =>
    links.some((link) => link.category === category)
  ), 'Выберите хотя бы по одной ссылке из обязательных блоков'),
  meta: z.object({
    title: z.string().min(PROJECT_LIMITS.meta.title.min, `Минимум ${PROJECT_LIMITS.meta.title.min} символов`).max(PROJECT_LIMITS.meta.title.max, `Максимум ${PROJECT_LIMITS.meta.title.max} символов`),
    description: z.string().min(PROJECT_LIMITS.meta.description.min, `Минимум ${PROJECT_LIMITS.meta.description.min} символов`).max(PROJECT_LIMITS.meta.description.max, `Максимум ${PROJECT_LIMITS.meta.description.max} символов`),
  }),
  roles: z.array(createProjectRoleSchema).min(1, 'Минимум 1 компетенция'),
  primaryTag: z.string().min(1, 'Выберите основной тег'),
  tags: z.array(
    z.string()).min(1, 'Выберите хотя бы один тег'),

  extraFieldsForAll:
    z.object({
      partnerName: z.string(),
      primaryTagName: z.string(),
      tags: z.array(z.string()),
    })
});

const audienceSegmentSchema = z.object({
  title: z.string().min(audience.title.min, 'Укажите название').max(audience.title.max, `Максимум ${audience.title.max} символов в названии аудитории`),
  description: z.string().min(audience.description.min, `Минимум ${audience.description.min} символов`).max(audience.description.max, `Максимум ${audience.description.max} символов`),
  minAge: z.number().min(audience.age.min, `Минимальный возраст должен быть не менее ${audience.age.min} года`),
  maxAge: z.number().max(audience.age.max, `Максимальный возраст должен быть не более ${audience.age.max} лет`),
});

const studyPrdSchema = z.object({
  prerequisites: z.string().min(prd.prerequisites.min, `Минимум ${prd.prerequisites.min} символов`).max(prd.prerequisites.max, `Максимум ${prd.prerequisites.max} символов`),
  projectGoal: z.string().min(prd.projectGoal.min, `Минимум ${prd.projectGoal.min} символов`).max(prd.projectGoal.max, `Максимум ${prd.projectGoal.max} символов`),
  keyFunctionality: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Добавьте минимум ${lists.count.min} функции`)
    .max(lists.count.max, `Максимум ${lists.count.max} функций`),
});

const casePrdSchema = z.object({
  prerequisites: z.string().min(prd.prerequisites.min, `Минимум ${prd.prerequisites.min} символов`).max(prd.prerequisites.max, `Максимум ${prd.prerequisites.max} символов`),
  audience: z.array(audienceSegmentSchema).min(audience.count.min, `Укажите хотя бы ${audience.count.min} сегмент аудитории`).max(audience.count.max, `Максимум ${audience.count.max} сегмента`),
  projectGoal: z.string().min(prd.projectGoal.min, `Минимум ${prd.projectGoal.min} символов`).max(prd.projectGoal.max, `Максимум ${prd.projectGoal.max} символов`),
  functional: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Функциональные требования обязательны (минимум ${lists.count.min})`)
    .max(lists.count.max, `Максимум ${lists.count.max} требований`),
  problemStatement: z.string().min(prd.problemStatement.min, `Минимум ${prd.problemStatement.min} символов`).max(prd.problemStatement.max, `Максимум ${prd.problemStatement.max} символов`),
});

const realPrdSchema = z.object({
  prerequisites: z.string().min(prd.prerequisites.min, `Минимум ${prd.prerequisites.min} символов`).max(prd.prerequisites.max, `Максимум ${prd.prerequisites.max} символов`),
  productVision: z.string().min(prd.productVision.min, `Минимум ${prd.productVision.min} символов`).max(prd.productVision.max, `Максимум ${prd.productVision.max} символов`),
  audience: z.array(audienceSegmentSchema).min(audience.count.min, `Укажите хотя бы ${audience.count.min} сегмент аудитории`).max(audience.count.max, `Максимум ${audience.count.max} сегмента`),
  projectGoal: z.string().min(prd.projectGoal.min, `Минимум ${prd.projectGoal.min} символов`).max(prd.projectGoal.max, `Максимум ${prd.projectGoal.max} символов`),
  businessGoal: z.string().min(prd.businessGoal.min, `Минимум ${prd.businessGoal.min} символов`).max(prd.businessGoal.max, `Максимум ${prd.businessGoal.max} символов`),
  functional: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Функциональные требования обязательны (минимум ${lists.count.min})`)
    .max(lists.count.max, `Максимум ${lists.count.max} требований`),
  nonFunctional: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Нефункциональные требования обязательны (минимум ${lists.count.min})`)
    .max(lists.count.max, `Максимум ${lists.count.max} требований`),
  keyFunctionality: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Добавьте минимум ${lists.count.min} функции`)
    .max(lists.count.max, `Максимум ${lists.count.max} функций`),
  problemStatement: z.string().min(prd.problemStatement.min, `Минимум ${prd.problemStatement.min} символов`).max(prd.problemStatement.max, `Максимум ${prd.problemStatement.max} символов`),
  businessMetrics: z
    .array(z.string().min(lists.itemLength.min, `Минимум ${lists.itemLength.min} символов`).max(lists.itemLength.max, `Максимум ${lists.itemLength.max} символов`))
    .min(lists.count.min, `Минимум ${lists.count.min} бизнес-метрики`)
    .max(lists.count.max, `Максимум ${lists.count.max} метрик`),
  projectPlan: z
    .array(z.string().min(PROJECT_LIMITS.projectPlan.itemLength.min, `Минимум ${PROJECT_LIMITS.projectPlan.itemLength.min} символов`).max(PROJECT_LIMITS.projectPlan.itemLength.max, `Максимум ${PROJECT_LIMITS.projectPlan.itemLength.max} символов`))
    .min(PROJECT_LIMITS.projectPlan.count.min, `Добавьте минимум ${PROJECT_LIMITS.projectPlan.count.min} пункт плана`)
    .max(PROJECT_LIMITS.projectPlan.count.max, `Максимум ${PROJECT_LIMITS.projectPlan.count.max} пунктов`),

});

export const createProjectSchema = z.discriminatedUnion('type', [
  z.object({ type: z.literal('Study'), prdMeta: studyPrdSchema }).merge(baseProjectSchema),
  z.object({ type: z.literal('Case'), prdMeta: casePrdSchema }).merge(baseProjectSchema),
  z.object({ type: z.literal('Real'), prdMeta: realPrdSchema }).merge(baseProjectSchema),
]);

export type CreateProjectFormValues = z.infer<typeof createProjectSchema>;

const step1Schema = z.object({
  meta: baseProjectSchema.shape.meta,
  primaryTag: baseProjectSchema.shape.primaryTag,
  tags: baseProjectSchema.shape.tags,
  partnerId: baseProjectSchema.shape.partnerId,
});

const step2Schema = z.discriminatedUnion('type', [
  z.object({ type: z.literal('Study'), prdMeta: studyPrdSchema }),
  z.object({ type: z.literal('Case'), prdMeta: casePrdSchema }),
  z.object({ type: z.literal('Real'), prdMeta: realPrdSchema }),
]);

const step3Schema = z.object({
  roles: baseProjectSchema.shape.roles,
});

const step4Schema = z.object({
  checkpoints: baseProjectSchema.shape.checkpoints,
  customCheckpoints: baseProjectSchema.shape.customCheckpoints,
  links: baseProjectSchema.shape.links,
});

const STEP_SCHEMAS: Record<number, z.ZodTypeAny> = {
  1: step1Schema,
  2: step2Schema,
  3: step3Schema,
  4: step4Schema,
};

export type StepErrors = Record<string, string[]>

export function getProjectStepErrors(step: number, values: CreateProjectFormValues): StepErrors {
  const result = STEP_SCHEMAS[step]?.safeParse(values)
  if (!result || result.success) return {}

  const errors: StepErrors = {}
  for (const issue of result.error.issues) {
    const key = issue.path.join('.')
    const messages = errors[key] ?? (errors[key] = [])
    messages.push(issue.message)
  }
  return errors
}
