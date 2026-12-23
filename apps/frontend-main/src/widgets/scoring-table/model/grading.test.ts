import { describe, expect, it } from 'vitest'
import { pluralizeHours, totalHours } from './computations'
import {
  cellTone,
  daysLeftLabel,
  draftKey,
  isEditable,
  isGradingBlocked,
  parseHoursInput,
  rowStatus,
  sprintTone,
  validateHoursInput,
} from './grading'
import type { StudentRow } from './types'

const student: StudentRow = {
  id: 'student', firstName: 'Анна', lastName: 'Иванова', role: '',
  hours: [0, null, null, null],
  weeks: [
    { weekNumber: 1, state: 'Open' },
    { weekNumber: 2, state: 'NotInProject' },
    { weekNumber: 3, state: 'Open' },
    { weekNumber: 4, state: 'BlockedOverdue' },
  ],
}

describe('grading indicators', () => {
  it.each([
    [undefined, true, 'locked', false],
    ['NotInProject', true, 'absent', false],
    ['LockedBeforeMidweek', false, 'locked', false],
    ['Open', false, 'warning', true],
    ['Open', true, 'filled', true],
    ['WarningNeedsGrading', false, 'danger', true],
    ['DangerNeedsGrading', true, 'filled', true],
    ['Closed', true, 'filled', false],
    ['BlockedOverdue', false, 'danger', false],
  ] as const)('handles %s (value present: %s)', (state, hasValue, tone, editable) => {
    expect(cellTone(state, hasValue)).toBe(tone)
    expect(isEditable(state)).toBe(editable)
  })

  it('prioritizes missing overdue grades over open and future weeks', () => {
    expect(rowStatus(['filled', 'absent'])).toBe('done')
    expect(rowStatus(['filled', 'locked'])).toBe('pending')
    expect(rowStatus(['locked', 'warning'])).toBe('warning')
    expect(rowStatus(['warning', 'danger'])).toBe('danger')
  })

  it('uses only the corresponding two weeks for each sprint while detecting blocks project-wide', () => {
    expect(sprintTone([student], 0)).toBe('normal')
    expect(sprintTone([student], 1)).toBe('danger')
    expect(sprintTone([{ ...student, weeks: student.weeks.slice(0, 3) }], 1)).toBe('attention')
    expect(isGradingBlocked([student])).toBe(true)
    expect(isGradingBlocked([])).toBe(false)
  })
})

describe('grading input and labels', () => {
  it.each([['', ''], ['abc', ''], [' 008ч ', '8'], ['000', '0'], ['40', '40'], ['41', null], ['168', null]])(
    'normalizes %j to %j', (input, expected) => expect(parseHoursInput(input)).toBe(expected),
  )

  it.each([
    ['', null],
    ['0', null],
    ['40', null],
    ['41', 'Допустимо от 0 до 40 часов в неделю'],
    ['168', 'Допустимо от 0 до 40 часов в неделю'],
    ['-1', 'Введите целое число от 0 до 40'],
    ['1.5', 'Введите целое число от 0 до 40'],
    ['abc', 'Введите целое число от 0 до 40'],
  ])('validates %j as %j', (input, expected) => {
    expect(validateHoursInput(input)).toBe(expected)
  })

  it('identifies a draft by sprint, student and week', () => {
    expect(draftKey(2, 'student', 1)).toBe('2:student:1')
  })

  it('shows the deadline label within five days of the sprint ending', () => {
    const dayWord = () => 'дней'
    for (const days of [null, -1, 6]) expect(daysLeftLabel(days, dayWord)).toBeNull()
    expect(daysLeftLabel(0, dayWord)).toBe('(последний день)')
    expect(daysLeftLabel(5, dayWord)).toBe('(осталось 5 дней)')
  })

  it('sums recorded hours and applies Russian plural rules', () => {
    expect(totalHours([null, 2, 0, 3])).toBe(5)
    expect(totalHours([])).toBe(0)
    expect([1, 4, 11, 21, 114].map(pluralizeHours)).toEqual([
      '1 час', '4 часа', '11 часов', '21 час', '114 часов',
    ])
  })
})
