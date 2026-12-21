export const parseDeadline = (deadline: string): Date | null => {
  const match = /^(\d{1,4})([-.])(\d{1,2})\2(\d{1,4})$/.exec(deadline);
  if (!match) return null;

  const [, first, , monthPart, last] = match;
  const [yearPart, dayPart] = first.length === 4 ? [first, last] : [last, first];
  if (yearPart.length !== 4 || dayPart.length > 2) return null;

  const year = Number(yearPart);
  const month = Number(monthPart) - 1;
  const day = Number(dayPart);
  const date = new Date(year, month, day);
  if (date.getFullYear() !== year || date.getMonth() !== month || date.getDate() !== day) return null;
  return date;
}

export const formatDeadline = (deadline: string): string => {
  const date = parseDeadline(deadline)
  if (!date) return deadline
  return date.toLocaleDateString('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' })
}

export const getDaysUntil = (deadline: string): number | null => {
  const date = parseDeadline(deadline)
  if (!date) return null
  const today = new Date()
  const toCalendarDay = (value: Date) => Date.UTC(value.getFullYear(), value.getMonth(), value.getDate())
  return (toCalendarDay(date) - toCalendarDay(today)) / (1000 * 60 * 60 * 24)
}

export const getPluralDays = (count: number): string => {
  const n = Math.abs(count) % 100;
  const n1 = n % 10;
  if (n > 10 && n < 20) return 'дней';
  if (n1 > 1 && n1 < 5) return 'дня';
  if (n1 === 1) return 'день';
  return 'дней';
}

export const formatDaysLeft = (count: number): string => {
  if (count < 0) return '0 дней'
  return `${count} ${getPluralDays(count)}`
}
