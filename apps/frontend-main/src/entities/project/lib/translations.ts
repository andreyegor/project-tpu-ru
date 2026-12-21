import type { ProjectFormat, ProjectStatus } from '../model/types'
import { assertNever } from '@/shared/lib'

export const getProjectFormatTranslation = (format: ProjectFormat) => {
  switch (format) {
    case 'Case':
      return 'Кейсовый'
    case 'Study':
      return 'Учебный'
    case 'Real':
      return 'Реальный'
  }
}

export const getProjectStatusTranslation = (status: ProjectStatus) => {
  switch (status) {
    case 'Completed':
      return 'Завершён'
    case 'InProgress':
      return 'В работе'
    case 'NeedsRework':
      return 'Требует доработки'
    case 'NotImplemented':
      return 'Не реализован'
    case 'Pending':
      return 'На модерации'
    case 'Recruiting':
      return 'Набор на проект'
    case 'RecruitmentCompleted':
      return 'Набор завершён'
    case 'Rejected':
      return 'Отклонён модератором'
    case 'Archived':
      return 'В архиве'
    default:
      return assertNever(status)
  }
}

export const getModerationStatusTranslation = (status: ProjectStatus) => {
  switch (status) {
    case 'Pending':
      return 'Ожидает модерации'
    case 'NeedsRework':
      return 'На доработке'
    case 'Rejected':
      return 'Отклонён'
    case 'Archived':
      return 'В архиве'
    default:
      return 'Опубликован'
  }
}
