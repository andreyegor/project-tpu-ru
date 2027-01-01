import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { getPartnerById, getPartners } from './requests'
import { queryKeys } from './queryKeys'

export const usePartners = (query = '', enabled = true) => {
  return useInfiniteQuery({
    queryKey: queryKeys.search(query),
    queryFn: ({ pageParam }) => getPartners(query, pageParam),
    initialPageParam: 0,
    getNextPageParam: page => page.nextOffset,
    select: data => data.pages.flatMap(page => page.partners),
    enabled,
    staleTime: 60 * 1000
  })
}

export const usePartnerById = (partnerId: string, enabled?: boolean) => {
  return useQuery({
    queryKey: queryKeys.partner(partnerId),
    queryFn: () => getPartnerById(partnerId),
    enabled: enabled,
    staleTime: 60 * 1000
  })
}
