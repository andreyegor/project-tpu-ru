import { expect, it } from 'vitest'
import { resolveProjectGrading } from './projectGrading'
import type { ProjectSprint, SprintGradingStatus } from './types'

const past: ProjectSprint = { id: 'first', isCurrent: false, startDate: '2026-03-01', endDate: '2026-03-15' }
const current: ProjectSprint = { id: 'second', isCurrent: true, startDate: '2026-03-16', endDate: '2026-03-31' }
const future: ProjectSprint = { id: 'third', isCurrent: false, startDate: '2026-04-01', endDate: '2026-04-15' }
const today = '2026-03-24'

const grading: SprintGradingStatus = {
  sprintId: current.id,
  overallState: 'WarningNeedsGrading',
  students: [{
    studentId: 7,
    studentName: 'Student',
    weeks: [
      { weekNumber: 1, state: 'WarningNeedsGrading' },
      { weekNumber: 2, state: 'Open' },
      { weekNumber: 3, state: 'Open', hours: 0 },
      { weekNumber: 4, state: 'LockedBeforeMidweek' },
    ],
  }],
}

it('locks the project when any sprint is blocked', () => {
  expect(resolveProjectGrading([past, current], [grading, {
    sprintId: past.id,
    overallState: 'BlockedOverdue',
  }], today)).toEqual({ state: 'BlockedOverdue', unratedCount: 0 })
})

it('counts available, ungraded weeks and treats a zero grade as saved', () => {
  expect(resolveProjectGrading([past, current, future], [grading], today))
    .toEqual({ state: 'WarningNeedsGrading', unratedCount: 2 })
})

it('uses the most recent started sprint when the current flag is absent', () => {
  expect(resolveProjectGrading(
    [future, { ...current, isCurrent: false }, past],
    [grading],
    today,
  )).toEqual({ state: 'WarningNeedsGrading', unratedCount: 2 })
})

it('keeps grading locked without a started sprint or a current grading record', () => {
  expect(resolveProjectGrading([future], [], today)).toEqual({ state: 'LockedBeforeMidweek', unratedCount: 0 })
  expect(resolveProjectGrading([current], [], today)).toEqual({ state: 'LockedBeforeMidweek', unratedCount: 0 })
})

it('closes grading when every available week has hours', () => {
  expect(resolveProjectGrading([current], [{
    sprintId: current.id,
    overallState: 'Open',
    students: [{ studentId: 7, studentName: 'Student', weeks: [{ weekNumber: 1, state: 'Open', hours: 0 }] }],
  }], today)).toEqual({ state: 'Closed', unratedCount: 0 })
})
