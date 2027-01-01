import { describe, expect, it } from 'vitest'
import type { Application } from '@/entities/application'
import type { ProjectCardData } from '@/entities/project'
import type { UserCard } from '@/entities/user'
import { toApplicationsPanelModel } from './toApplicationsPanelModel'
import { getInvitationAction } from './getInvitationAction'

const role = (roleId: string, placeUserIds: number[] = [], places = placeUserIds.length): ProjectCardData['roles'][number] => ({
  roleId, places, placeUserIds, placesCount: 1, minPlacesCount: 0,
  meta: { name: 'Дизайнер', description: '' }, skills: [],
})

const member = (userId: number, roles?: string[]): UserCard => ({
  userId, roles, email: '', meta: { firstName: 'Участник', lastName: String(userId) },
})

const application = (studentID: number, status: Application['status'] = 'pending', applicationType: Application['applicationType'] = 'Application'): Application => ({
  applicationID: `${studentID}-${applicationType}`, studentID, roleID: 'open', projectId: 'project',
  status, applicationType, createdAt: new Date('2026-09-01'),
})

describe('applications panel model', () => {
  it('keeps duplicate role labels in order and lists a legacy assignment only once', () => {
    const legacyMember = member(2, ['Дизайнер'])
    const mentor = member(3, ['Curator'])
    const model = toApplicationsPanelModel({
      roles: [role('open'), role('legacy', [], 1), role('explicit', [4])],
      team: [legacyMember, mentor],
    })

    expect(model.openRoles).toMatchObject([{ roleId: 'open', occurrenceIndex: 1, totalOccurrences: 3 }])
    expect(model.occupiedRoleItems).toMatchObject([
      { role: { roleId: 'legacy', occurrenceIndex: 2 }, user: legacyMember },
      { role: { roleId: 'explicit', occurrenceIndex: 3 }, user: { userId: 4 } },
    ])
    expect(model.unassignedTeamMembers).toEqual([mentor])
    expect(model.teamUserIds).toEqual([2, 3, 4])
  })

  it('shows a new application after removal even when another student still occupies a place', () => {
    const pending = application(3)
    const model = toApplicationsPanelModel({
      roles: [{ ...role('open', [4]), placesCount: 2 }],
      applications: [application(3, 'approved'), application(5, 'approved', 'Invitation'), pending],
    })

    expect(model.occupiedUserIds).toEqual(new Set([4]))
    expect(model.openRoles).toHaveLength(1)
    expect(model.applicationsByRole.get('open')).toContain(pending)
    expect(getInvitationAction(5, 'open', model.applicationsByRole.get('open') ?? [], false)).toEqual({ type: 'Invite' })
  })

  it('hides occupied students’ applications but keeps invitations and students from finished projects', () => {
    const visible = [application(2, 'pending', 'Invitation'), application(6), application(7)]
    const model = toApplicationsPanelModel({
      roles: [role('open')],
      team: [member(2)],
      applications: [application(2), application(3, 'approved'), application(4), ...visible],
      projects: [
        { status: 'InProgress', roles: [role('active', [4])] },
        { status: 'NotImplemented', roles: [role('finished', [6])] },
      ],
    })

    expect(model.occupiedUserIds).toEqual(new Set([2, 4]))
    expect(model.applicationsByRole.get('open')).toEqual(visible)
  })
})

describe('invitation actions', () => {
  it('does not invite someone who already rejected an invitation for this role', () => {
    const rejected = application(2, 'rejected', 'Invitation')
    expect(getInvitationAction(2, 'open', [rejected], false)).toEqual({ type: 'InviteRejected' })
    expect(getInvitationAction(2, 'other-role', [rejected], false)).toEqual({ type: 'Invite' })
    expect(getInvitationAction(3, 'open', [rejected], false)).toEqual({ type: 'Invite' })
  })

  it('blocks occupied users and lets a free applicant be accepted directly', () => {
    const pending = application(2)
    expect(getInvitationAction(2, 'open', [pending], true)).toEqual({ type: 'AlreadyInCommand' })
    expect(getInvitationAction(2, 'open', [pending], false)).toEqual({
      type: 'FeedbackResponse', applicationId: pending.applicationID,
    })
    expect(getInvitationAction(2, 'open', [application(2, 'closed')], false)).toEqual({ type: 'Invite' })
  })
})
