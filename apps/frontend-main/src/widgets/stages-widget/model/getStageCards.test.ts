import { describe, expect, it } from 'vitest'
import type { Application } from '@/entities/application'
import { mapDraftToProjectCardData, type ProjectCardData, type ProjectStatus } from '@/entities/project'
import { getStageCards } from './getStageCards'

const project = (status: ProjectStatus, freePlaces = false): ProjectCardData => {
  const draft = mapDraftToProjectCardData({ type: 'Study' })
  if (!draft) throw new Error('Expected a project fixture')
  return {
    ...draft,
    status,
    roles: [{
      roleId: 'design',
      placesCount: 1,
      minPlacesCount: 1,
      places: freePlaces ? 0 : 1,
      placeUserIds: freePlaces ? [] : [7],
      skills: [],
      meta: { name: 'Дизайн', description: '' },
    }],
  }
}

const pending: Application = {
  applicationID: 'app-1',
  studentID: 7,
  roleID: 'design',
  projectId: 'p-1',
  createdAt: new Date(2026, 9, 1),
  status: 'pending',
  applicationType: 'Application',
}

const defaults = { managedProjectsList: [], applicationQueries: [] }

describe('platform activity cards', () => {
  it('counts active projects, pending student applications and available liked projects separately', () => {
    expect(getStageCards('Student', {
      ...defaults,
      participatingData: { total: 2, projects: [project('InProgress'), project('Archived')] },
      applicationsData: { applications: [pending, { ...pending, status: 'approved' }, { ...pending, applicationType: 'Invitation' }] },
      likedData: { total: 5, projects: [project('Recruiting', true), project('Recruiting'), project('Completed', true)] },
    })).toEqual([
      { type: 'projects', count: 1, snippet: '1 активный' },
      { type: 'feedback', count: 1, snippet: 'ещё 4 доступно' },
      { type: 'likes', count: 5, snippet: '1 актуален' },
    ])
  })

  it('reports a full application limit and distinguishes completed projects from an empty list', () => {
    expect(getStageCards('Student', {
      ...defaults,
      participatingData: { total: 1, projects: [project('Completed')] },
      applicationsData: { applications: Array.from({ length: 5 }, (_, index) => ({ ...pending, applicationID: `${index}` })) },
    })).toEqual([
      { type: 'projects', count: 0, snippet: 'все завершены' },
      { type: 'feedback', count: 5, snippet: 'достигнут лимит' },
      { type: 'likes', count: 0, snippet: 'нет отмеченных' },
    ])
  })

  it('uses current capacity for curator projects and counts only pending responses', () => {
    const occupied = project('RecruitmentCompleted')
    const managedProjectsList = [project('RecruitmentCompleted', true), occupied, project('Pending')]
    expect(getStageCards('Curator', {
      managedProjectsList,
      managedData: { total: 4, projects: [...managedProjectsList, project('Archived')] },
      applicationQueries: [
        {
          data: {
            applications: [
              { ...pending, studentID: 99 },
              { ...pending, studentID: 7 },
              { ...pending, studentID: 100, applicationType: 'Invitation' },
              { ...pending, studentID: 101, status: 'closed' },
            ],
          },
        },
        { data: { applications: [{ ...pending, studentID: 98 }] } },
        {},
      ],
    })).toEqual([
      { type: 'curator-projects', count: 3, snippet: '1 в наборе, 1 в работе' },
      { type: 'curator-requests', count: 1, snippet: 'ждут рассмотрения' },
    ])
  })

  it('uses the server total for pending moderation', () => {
    expect(getStageCards('Moderator', {
      ...defaults,
      pendingProjectsData: { total: 7, projects: [project('Pending')] },
    })).toEqual([{ type: 'moderator-projects', count: 7, snippet: 'ожидают проверки' }])
    expect(getStageCards('Moderator', defaults)).toEqual([
      { type: 'moderator-projects', count: 0, snippet: 'все проверены' },
    ])
  })
})
