import type { Application } from '@/entities/application'

export type InvitationAction =
  | { type: 'Invite' | 'InviteRejected' | 'AlreadyInCommand' }
  | { type: 'FeedbackResponse'; applicationId: string }

export function getInvitationAction(
  candidateId: number,
  roleId: string | undefined,
  applications: readonly Application[],
  alreadyInTeam: boolean,
): InvitationAction {
  const forCandidate = applications.filter(application =>
    application.studentID === candidateId && (!roleId || application.roleID === roleId),
  )
  if (forCandidate.some(application => application.applicationType === 'Invitation' && application.status === 'rejected')) {
    return { type: 'InviteRejected' }
  }
  if (alreadyInTeam) return { type: 'AlreadyInCommand' }

  const direct = forCandidate.find(application => application.applicationType === 'Application' && application.status === 'pending')
  return direct ? { type: 'FeedbackResponse', applicationId: direct.applicationID } : { type: 'Invite' }
}
