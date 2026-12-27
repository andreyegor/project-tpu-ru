export const queryKeys = {
  all: ['checkpoints'] as const,
  list: (limit: number, offset: number) => [...queryKeys.all, 'list', { limit, offset }] as const,
  current: () => [...queryKeys.all, 'current'] as const,
  group: (groupId: string) => [...queryKeys.all, groupId] as const
}
