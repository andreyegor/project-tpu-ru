import { describe, expect, it } from 'vitest'
import { getCourseRestrictionText, isProjectCourseEligible } from './courseEligibility'
import { getMemberRoleName } from './getMemberRoleName'
import { getProjectDates } from './getProjectDates'
import { getProjectPlural, getScorePlural, getScoreWord } from './plurals'
import { getPublicProjectStatus, hasFreePlace, hasFreePlaces, isActiveParticipatingProject } from './publicStatus'
import { getStudentProjectHours } from './timesheet'
import { mapDraftToProjectCardData } from './mapDraftToProjectCardData'
import type { ProjectCardData, ProjectStatus } from '../model/types'

const role = {
  roleId: 'role',
  placesCount: 2,
  minPlacesCount: 1,
  places: 2,
  placeUserIds: [10, 11],
  meta: { name: 'Developer', description: '' },
  skills: [],
}

function projectWithStatus(status: ProjectStatus, roles: ProjectCardData['roles']): ProjectCardData {
  const draft = mapDraftToProjectCardData({ type: 'Study' })
  if (!draft) throw new Error('Expected a project fixture')
  return { ...draft, status, roles }
}

describe('project recruitment', () => {
  it('calculates free places from actual team assignments', () => {
    expect(hasFreePlace(role)).toBe(false)
    expect(hasFreePlace({ ...role, placeUserIds: [10] })).toBe(true)
    expect(hasFreePlaces(projectWithStatus('Recruiting', []))).toBe(false)
  })

  it('updates recruitment status as the number of occupied places changes', () => {
    expect(getPublicProjectStatus(projectWithStatus('Recruiting', [role]))).toBe('RecruitmentCompleted')
    expect(getPublicProjectStatus(projectWithStatus('RecruitmentCompleted', [{ ...role, placeUserIds: [10] }]))).toBe('Recruiting')
  })

  it.each(['InProgress', 'Completed', 'NotImplemented', 'Rejected', 'Archived', 'Pending', 'NeedsRework'] as const)(
    'preserves %s regardless of open slots', (status) => {
      expect(getPublicProjectStatus(projectWithStatus(status, [{ ...role, placeUserIds: [] }]))).toBe(status)
    },
  )

  it('treats active projects, including the old Active state, as participation', () => {
    expect(isActiveParticipatingProject({ status: 'Active' })).toBe(true)
    expect(isActiveParticipatingProject({ status: 'RecruitmentCompleted' })).toBe(true)
    expect(isActiveParticipatingProject({ status: 'NotImplemented' })).toBe(false)
    expect(isActiveParticipatingProject({ status: 'Completed' })).toBe(false)
    expect(isActiveParticipatingProject({ status: 'Archived' })).toBe(false)
    expect(isActiveParticipatingProject({ status: 'Rejected' })).toBe(false)
  })
})

describe('project dates', () => {
  it('uses the earliest and latest valid checkpoints regardless of order', () => {
    const start = new Date('2026-02-01T00:00:00Z')
    const end = new Date('2026-06-01T00:00:00Z')

    expect(getProjectDates([
      { title: 'Unknown', deadline: new Date(NaN) },
      { title: 'End', deadline: end },
      { title: 'Start', deadline: start },
    ])).toEqual({ opening: start, closure: end })
    expect(getProjectDates([])).toEqual({ opening: undefined, closure: undefined })
  })
})

describe('project participants', () => {
  it('joins the named roles assigned to a member', () => {
    const project = { roles: [role, { placeUserIds: [10] }, { placeUserIds: [10], meta: { name: 'Tester' } }] }

    expect(getMemberRoleName(10, project)).toBe('Developer, Tester')
    expect(getMemberRoleName(11, project)).toBe('Developer')
    expect(getMemberRoleName(12, project)).toBeUndefined()
    expect(getMemberRoleName()).toBeUndefined()
  })

  it('finds aggregate hours by numeric or string user ID', () => {
    const summary = { projectId: 'project', students: [{ studentId: 10, studentName: 'Student', totalHours: 16 }] }

    expect(getStudentProjectHours(summary, 10)).toBe(16)
    expect(getStudentProjectHours(summary, '10')).toBe(16)
    expect(getStudentProjectHours(summary, 11)).toBe(0)
    expect(getStudentProjectHours()).toBe(0)
  })

  it('enforces course requirements only when a known course is provided', () => {
    expect(isProjectCourseEligible('Study', 2)).toBe(true)
    expect(isProjectCourseEligible('Study', 3)).toBe(false)
    expect(isProjectCourseEligible('Real', 2)).toBe(false)
    expect(isProjectCourseEligible('Real', 4)).toBe(true)
    expect(isProjectCourseEligible('Case', 4)).toBe(true)
    expect(isProjectCourseEligible('Case', 5)).toBe(false)
    expect(isProjectCourseEligible('Real', null)).toBe(true)
    expect(isProjectCourseEligible(undefined, 2)).toBe(true)
    expect(getCourseRestrictionText('Real')).toContain('3–4')
  })
})

describe('project and score pluralization', () => {
  it.each([
    [1, 'проект', 'балл'],
    [4, 'проекта', 'балла'],
    [11, 'проектов', 'баллов'],
    [24, 'проекта', 'балла'],
    [25, 'проектов', 'баллов'],
  ])('selects the forms for %s', (count, projectWord, scoreWord) => {
    expect(getProjectPlural(count)).toBe(`${count} ${projectWord}`)
    expect(getScorePlural(count)).toBe(`${count} ${scoreWord}`)
    expect(getScoreWord(count)).toBe(scoreWord)
  })
})
