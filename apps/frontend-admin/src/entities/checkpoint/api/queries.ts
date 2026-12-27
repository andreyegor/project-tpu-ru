import { useQuery } from '@tanstack/react-query'
import { queryKeys } from './queryKeys'
import { getCheckpointGroups, getCurrentCheckpointGroup } from './requests'

export const useCheckpointGroups = (limit: number = 10, offset: number = 0) => {
  return useQuery({
    queryKey: queryKeys.list(limit, offset),
    queryFn: () => getCheckpointGroups(limit, offset),
    staleTime: 60 * 1000
  })
}

export const useCurrentCheckpointGroup = () => {
  return useQuery({
    queryKey: queryKeys.current(),
    queryFn: getCurrentCheckpointGroup,
    retry: false,
    staleTime: 60 * 1000
  })
}
