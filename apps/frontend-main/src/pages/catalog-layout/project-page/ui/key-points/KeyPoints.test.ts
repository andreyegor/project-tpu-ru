import { describe, expect, it } from 'vitest'
import { formatProjectDuration } from './KeyPoints'

describe('formatProjectDuration', () => {
  it('returns null for fewer than two valid dates', () => {
    expect(formatProjectDuration([])).toBeNull()
    expect(formatProjectDuration([{ title: 'Start', deadline: '01-09-2026' }])).toBeNull()
  })

  it('formats short durations in days or weeks', () => {
    expect(formatProjectDuration([
      { title: 'Start', deadline: '01-09-2026' },
      { title: 'End', deadline: '06-09-2026' },
    ])).toBe('5 дней')

    expect(formatProjectDuration([
      { title: 'Start', deadline: '01-09-2026' },
      { title: 'End', deadline: '22-09-2026' },
    ])).toBe('3 недели')
  })

  it('formats longer durations in months', () => {
    expect(formatProjectDuration([
      { title: 'Start', deadline: '01-09-2026' },
      { title: 'End', deadline: '25-12-2026' },
    ])).toBe('4 месяца')
  })
})
