import type { ProjectStatus } from '../model/types'

/**
 * Matches backend ProjectService.scala:285-315 status transition rules.
 */
export function getAllowedStatusTransitions(
  currentStatus: ProjectStatus,
  capabilities: readonly string[] = []
): ProjectStatus[] {
  const has = (cap: string) => capabilities.includes(cap)

  switch (currentStatus) {
    case 'needsrework':
      return has('CanPendProjects') ? ['pending'] : []
    case 'pending':
      return has('CanReviewProjects') ? ['recruiting', 'needsrework', 'rejected'] : []
    case 'recruiting':
    case 'recruitmentcompleted':
    case 'inprogress':
    case 'completed':
      return has('CanNotImplementAnyProject') ? ['notimplemented'] : []
    case 'rejected':
    case 'notimplemented':
      return []
    default:
      return []
  }
}

export function statusRequiresComment(status: ProjectStatus | ''): boolean {
  return status === 'needsrework' || status === 'rejected'
}
