import { afterEach, describe, expect, it, vi } from 'vitest'
import { formatDaysLeft, formatDeadline, getDaysUntil, getPluralDays, parseDeadline } from './deadlinesUtils'
import { mapDateToBackendString, mapDateToLocalString, mapStringToDate } from './mappers'

afterEach(() => {
  vi.useRealTimers()
})

describe('calendar deadlines', () => {
  it.each(['2024-02-29', '29-02-2024', '29.02.2024'])('parses %s as a local date', value => {
    expect(parseDeadline(value)).toEqual(new Date(2024, 1, 29))
  })

  it.each(['2025-02-29', '31.04.2025', '2025-00-10', '2025-02.03', 'abc-1-2025', '', '2025-2-0'])('rejects %j', value => {
    expect(parseDeadline(value)).toBeNull()
    expect(formatDeadline(value)).toBe(value)
    expect(getDaysUntil(value)).toBeNull()
  })

  it('returns signed calendar days from the local date', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 9, 25, 17))

    expect(getDaysUntil('24.10.2026')).toBe(-1)
    expect(getDaysUntil('25.10.2026')).toBe(0)
    expect(getDaysUntil('26.10.2026')).toBe(1)
    expect(formatDeadline('2026-10-25')).toContain('25 октября 2026')
  })

  it.each([[0, 'дней'], [1, 'день'], [4, 'дня'], [11, 'дней'], [23, 'дня'], [-21, 'день']])('inflects %i as %s', (count, word) => {
    expect(getPluralDays(count)).toBe(word)
    expect(formatDaysLeft(count)).toBe(count < 0 ? '0 дней' : `${count} ${word}`)
  })
})

describe('date mappers', () => {
  it('round-trips local dates without swapping day and month', () => {
    const date = new Date(2026, 2, 4)
    expect(mapDateToBackendString(date)).toBe('2026-03-04')
    expect(mapDateToLocalString(date, { digitsOnly: true })).toBe('04.03.2026')
    expect(mapStringToDate('04.03.2026')).toEqual(date)
    expect(mapStringToDate('2026-03-04')).toEqual(date)
  })

  it('keeps timestamp offsets and falls back to today for bad input', () => {
    vi.useFakeTimers()
    const today = new Date(2026, 10, 30, 12)
    vi.setSystemTime(today)

    expect(mapStringToDate('2026-03-04T12:00:00+07:00')).toEqual(new Date('2026-03-04T05:00:00Z'))
    expect(mapStringToDate('')).toEqual(today)
    expect(mapStringToDate('2026-02-30')).toEqual(today)
    expect(mapStringToDate('bad date')).toEqual(today)
  })
})
