import { describe, expect, it } from 'vitest'
import type { ProjectCardData, ProjectSprint, SprintGradingStatus } from '@/entities/project'
import type { UserCard } from '@/entities/user'
import { toMyHoursModel } from './toMyHoursModel'
import { toScoringModel, toSprintAxis } from './toScoringModel'

const past: ProjectSprint = { id: 'past', startDate: '2026-09-01', endDate: '2026-09-14', isCurrent: false }
const current: ProjectSprint = { id: 'current', startDate: '2026-09-15', endDate: '2026-09-28', isCurrent: true }
const future: ProjectSprint = { id: 'future', startDate: '2026-09-29', endDate: '2026-10-12', isCurrent: false }
const sprints = [future, current, past]

const member = (userId: number): UserCard => ({
  userId, email: '', meta: { firstName: 'Студент', lastName: String(userId) },
})

const projectRoles: ProjectCardData['roles'] = [{
  roleId: 'assignment', roleTypeId: 'designer', places: 1, placesCount: 1, minPlacesCount: 0,
  placeUserIds: [42], meta: { name: 'Дизайнер', description: '' }, skills: [],
}]

describe('sprint axis', () => {
  it('sorts a copy, marks future sprints and changes weeks at the seven-day boundary', () => {
    const firstWeek = toSprintAxis(sprints, '2026-09-21')
    const secondWeek = toSprintAxis(sprints, '2026-09-22')

    expect(sprints.map(sprint => sprint.id)).toEqual(['future', 'current', 'past'])
    expect(firstWeek.ordered.map(sprint => sprint.id)).toEqual(['past', 'current', 'future'])
    expect(firstWeek.sprints.map(sprint => sprint.isFuture)).toEqual([false, false, true])
    expect(firstWeek.currentWeekIndex).toBe(2)
    expect(secondWeek.currentWeekIndex).toBe(3)
    expect(toSprintAxis([past, future], '2026-09-22').currentWeekIndex).toBe(-1)
  })
})

describe('project scoring model', () => {
  it('aligns local and absolute week numbers, retains zero and distinguishes missing data from absence', () => {
    const gradings: SprintGradingStatus[] = [
      {
        sprintId: 'past', overallState: 'Closed', students: [{
          studentId: 7, studentName: 'Иван Петров', weeks: [
            { weekNumber: 2, hours: 10, state: 'Closed' },
            { weekNumber: 1, hours: 0, state: 'Closed' },
          ],
        }],
      },
      {
        sprintId: 'current', overallState: 'Open', students: [{
          studentId: 42, studentName: 'Анна Иванова', weeks: [{ weekNumber: 4, state: 'Open' }],
        }],
      },
      { sprintId: 'unknown', overallState: 'Open', students: [{ studentId: 99, studentName: 'Лишняя строка' }] },
    ]
    const model = toScoringModel({ sprints, gradings, team: [member(7), member(55)], projectRoles, today: '2026-09-22', viewerId: '42' })

    expect(model.students.map(student => student.id)).toEqual(['42', '7'])
    expect(model.students[0]).toMatchObject({
      isViewer: true, firstName: 'Анна', lastName: 'Иванова', role: 'Дизайнер',
      competency: { id: 'designer', name: 'Дизайнер' },
    })
    expect(model.students[0].weeks).toEqual([
      { weekNumber: 1, state: 'NotInProject' }, { weekNumber: 2, state: 'NotInProject' },
      { weekNumber: 1, state: 'NotInProject' }, { weekNumber: 4, state: 'Open' },
      null, null,
    ])
    expect(model.students[1].hours).toEqual([0, 10, null, null, null, null])
  })

  it('retains team rows before the first timesheet is available', () => {
    const model = toScoringModel({ sprints: [future], gradings: [], team: [member(7)], today: '2026-09-22' })
    expect(model.students).toMatchObject([{ id: '7', hours: [null, null], weeks: [null, null] }])
  })
})

describe('personal scoring model', () => {
  it('distinguishes past absences from future and ungraded weeks', () => {
    const summary = {
      projectId: 'project',
      students: [{
        studentId: 42, studentName: 'Анна Иванова', totalHours: 0,
        sprints: [{ sprintId: 'current', hoursByWeeks: [0], totalHours: 0 }],
      }],
    }
    const model = toMyHoursModel({ sprints, summary, studentId: '42', today: '2026-09-22' })

    expect(model.currentWeekIndex).toBe(3)
    expect(model.hours).toEqual([null, null, 0, null, null, null])
    expect(model.absent).toEqual([true, true, false, false, false, false])
    const unknownStudent = toMyHoursModel({ sprints, summary, studentId: '8', today: '2026-09-22' })
    expect(unknownStudent.absent).toEqual([false, false, false, false, false, false])
  })
})
