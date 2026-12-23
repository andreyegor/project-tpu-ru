import { describe, expect, it } from 'vitest'
import type { Application } from '../model/types'
import {
  collectOccupiedUserIds,
  countActionableApplications,
  isOpenApplicationRole,
} from './actionableApplications'

const app = (
  studentID: number,
  roleID = 'open',
  status: Application['status'] = 'pending',
  applicationType: Application['applicationType'] = 'Application'
): Pick<Application, 'roleID' | 'studentID' | 'status' | 'applicationType'> => ({
  roleID,
  studentID,
  status,
  applicationType,
})

describe('actionable applications', () => {
  it('detects open roles by explicit occupants and legacy places count', () => {
    expect(isOpenApplicationRole({ roleId: 'open', places: 0, placeUserIds: [] })).toBe(true)
    expect(isOpenApplicationRole({ roleId: 'taken', places: 1, placeUserIds: [101] })).toBe(false)
    expect(isOpenApplicationRole({ roleId: 'legacy', places: 1, placeUserIds: [] })).toBe(false)
  })

  it('counts only pending direct applications on open roles from free students', () => {
    const roles = [
      { roleId: 'open', places: 0, placeUserIds: [] },
      { roleId: 'taken', places: 1, placeUserIds: [101] },
      { roleId: 'legacy', places: 1, placeUserIds: [] },
    ]
    const projects = [
      { status: 'Recruiting', roles: [{ placeUserIds: [102] }] },
      { status: 'RecruitmentCompleted', roles: [{ placeUserIds: [103] }] },
      { status: 'InProgress', roles: [{ placeUserIds: [104] }] },
      { status: 'Completed', roles: [{ placeUserIds: [106] }] },
      { status: 'NotImplemented', roles: [{ placeUserIds: [107] }] },
    ]

    expect(collectOccupiedUserIds({
      roles,
      teamUserIds: [105],
      applications: [app(108, 'open', 'approved')],
      projects,
    })).toEqual(new Set([101, 102, 103, 104, 105, 108]))

    expect(countActionableApplications({
      roles,
      teamUserIds: [105],
      projects,
      applications: [
        app(2, 'open'),
        app(106, 'open'),
        app(107, 'open'),
        app(2, 'taken'),
        app(2, 'legacy'),
        app(102, 'open'),
        app(103, 'open'),
        app(104, 'open'),
        app(105, 'open'),
        app(108, 'open', 'approved'),
        app(108, 'open', 'pending'),
        app(9, 'open', 'pending', 'Invitation'),
        app(10, 'open', 'rejected'),
        app(11, 'open', 'cancelled'),
        app(12, 'open', 'closed'),
      ],
    })).toBe(3)
  })
})
