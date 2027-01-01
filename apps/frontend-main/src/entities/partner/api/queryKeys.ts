export const queryKeys = {
  all: ['partners'] as const,
  search: (query: string) => [...queryKeys.all, 'search', query] as const,
  partner: (id: string) => [...queryKeys.all, 'partner', id] as const
}
