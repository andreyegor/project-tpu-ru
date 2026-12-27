export const queryKeys = {
  all: ['projects'] as const,
  lists: () => [...queryKeys.all, 'list'] as const,
  list: (params: object) => [...queryKeys.lists(), params] as const,
  details: () => [...queryKeys.all, 'detail'] as const,
  detail: (id: string) => [...queryKeys.details(), id] as const,
  team: (id: string) => [...queryKeys.all, 'team', id] as const,
  review: (id: string) => [...queryKeys.all, 'review', id] as const,
  user: (userId: string) => [...queryKeys.all, 'user', userId] as const,
  userList: (userId: string, params: object) => [...queryKeys.user(userId), params] as const,
  reportSnapshot: () => [...queryKeys.all, 'report-snapshot'] as const,
  allSnapshot: () => [...queryKeys.all, 'all-snapshot'] as const,
  sprints: (projectId: string) => [...queryKeys.all, 'sprints', projectId] as const,
  timesheetSummary: (projectId: string) => [...queryKeys.all, 'timesheet-summary', projectId] as const,
  proposalsAll: () => [...queryKeys.all, 'proposals'] as const,
  proposals: (params: object) => [...queryKeys.proposalsAll(), 'list', params] as const,
  proposal: (projectId: string) => [...queryKeys.proposalsAll(), 'project', projectId] as const
}
