import { create } from 'zustand'
import type { SortKey } from './types'
import type { ProjectFormat } from '@/entities/project'

interface FilterState {
  projectTypes: Set<ProjectFormat>
  tags: Set<string>
  competencies: Set<string>
  sort: Exclude<SortKey, 'relevance'>
  isRelevanceSort: boolean

  query: string
  limit: number
  page: number

  toggleProjectType: (value: ProjectFormat) => void
  toggleTag: (value: string) => void
  toggleCompetency: (value: string) => void
  toggleIsRelevanceSort: (value?: boolean) => void

  setSort: (value: Exclude<SortKey, 'relevance'>) => void

  setQuery: (query: string) => void
  setLimit: (limit: number) => void
  setPage: (page: number) => void

  reset: () => void
}

export const useFilterStore = create<FilterState>(set => ({
  projectTypes: new Set(),
  tags: new Set(),
  competencies: new Set(),
  sort: 'created_desc',
  isRelevanceSort: false,

  query: '',
  limit: 20,
  page: 1,

  toggleProjectType: value =>
    set(state => {
      const newProjectTypes = new Set(state.projectTypes)
      if (newProjectTypes.has(value)) {
        newProjectTypes.delete(value)
      } else {
        newProjectTypes.add(value)
      }
      return { projectTypes: newProjectTypes, page: 1 }
    }),
  toggleTag: value =>
    set(state => {
      const newTags = new Set(state.tags)
      if (newTags.has(value)) {
        newTags.delete(value)
      } else {
        newTags.add(value)
      }
      return { tags: newTags, page: 1 }
    }),
  toggleCompetency: value =>
    set(state => {
      const newCompetencies = new Set(state.competencies)
      if (newCompetencies.has(value)) {
        newCompetencies.delete(value)
      } else {
        newCompetencies.add(value)
      }
      return { competencies: newCompetencies, page: 1 }
    }),
  toggleIsRelevanceSort: value => set(state => {
    const isRelevanceSort = value ?? !state.isRelevanceSort
    return isRelevanceSort === state.isRelevanceSort ? state : { isRelevanceSort, page: 1 }
  }),

  setSort: value => set(state => value === state.sort ? state : { sort: value, page: 1 }),

  setQuery: value => set(state => value === state.query ? state : { query: value, page: 1 }),
  setLimit: value => set(state => value === state.limit ? state : { limit: value, page: 1 }),
  setPage: value => set({ page: value }),

  reset: () =>
    set({
      projectTypes: new Set(),
      tags: new Set(),
      competencies: new Set(),
      query: '',
      page: 1,
      isRelevanceSort: false
    })
}))

