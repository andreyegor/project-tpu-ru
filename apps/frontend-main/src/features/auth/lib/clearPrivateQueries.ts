import type { QueryClient } from '@tanstack/react-query'
import { userKeys } from '@/entities/user'
import { applicationKeys } from '@/entities/application'
import { complaintKeys } from '@/entities/complaint'
import { projectQueryKeys } from '@/entities/project'

/**
 * Cancels and removes ONLY user-private queries on logout / session expiration.
 * Public catalog, tags, competencies, and skills queries remain intact so the
 * guest catalog never hangs or loses in-flight responses.
 */
export function clearPrivateQueries(queryClient: QueryClient): void {
  const privatePrefixes: readonly (readonly unknown[])[] = [
    userKeys.all,
    applicationKeys.all,
    complaintKeys.all,
    projectQueryKeys.likedList(),
    projectQueryKeys.managedList(),
    projectQueryKeys.curatedList(),
    projectQueryKeys.participatingList(),
    projectQueryKeys.appliedList(),
    projectQueryKeys.draft(),
    ['projects', 'list', 'liked'],
    ['projects', 'list', 'managed'],
    ['projects', 'list', 'curated'],
    ['projects', 'list', 'participating'],
    ['projects', 'list', 'applied'],
    ['projects', 'review'],
  ]

  for (const queryKey of privatePrefixes) {
    void queryClient.cancelQueries({ queryKey })
    queryClient.removeQueries({ queryKey })
  }
}
