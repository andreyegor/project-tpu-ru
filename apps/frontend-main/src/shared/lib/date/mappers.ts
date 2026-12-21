import { parseDeadline } from './deadlinesUtils'

export const mapDateToLocalString = (date: Date, params?: { digitsOnly?: boolean; year?: boolean; time?: boolean }) =>
  params?.digitsOnly
    ? date.toLocaleDateString('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric'
      })
    : date
        .toLocaleString('ru-RU', {
          day: 'numeric',
          month: 'long',
          ...(params?.time && { hour: '2-digit', minute: '2-digit' }),
          ...(params?.year && { year: 'numeric' })
        })
        .replace(' в ', ' в ')

export const mapDateToBackendString = (date: Date) => {
  const day = date.getDate().toString().padStart(2, '0')
  const month = (date.getMonth() + 1).toString().padStart(2, '0')
  const year = date.getFullYear().toString()
  return `${year}-${month}-${day}`
}

/**
 @param date Строка формата YYYY-MM-DD, ISO или DD.MM.YYYY
 */
export const mapStringToDate = (date: string): Date => {
  if (!date) return new Date()
  if (/^\d+[.-]\d+[.-]\d+$/.test(date)) return parseDeadline(date) ?? new Date()

  const parsed = new Date(date)
  return Number.isNaN(parsed.getTime()) ? new Date() : parsed
}
