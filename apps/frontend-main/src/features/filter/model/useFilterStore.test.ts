import { beforeEach, describe, expect, it } from 'vitest'
import { useFilterStore } from './useFilterStore'

const state = useFilterStore.getState

beforeEach(() => {
  useFilterStore.setState(useFilterStore.getInitialState(), true)
})

describe('project filters', () => {
  it('toggles filters and starts each changed result set on its first page', () => {
    const initial = state()
    initial.setPage(5)
    initial.toggleProjectType('Study')
    expect(state().projectTypes).toEqual(new Set(['Study']))
    expect(initial.projectTypes.size).toBe(0)
    expect(state().page).toBe(1)

    initial.setPage(3)
    initial.toggleTag('robotics')
    expect(state().tags).toEqual(new Set(['robotics']))
    expect(state().page).toBe(1)

    initial.setPage(4)
    initial.toggleCompetency('testing')
    expect(state().competencies).toEqual(new Set(['testing']))
    expect(state().page).toBe(1)

    initial.toggleProjectType('Study')
    initial.toggleTag('robotics')
    initial.toggleCompetency('testing')
    expect(state()).toMatchObject({ projectTypes: new Set(), tags: new Set(), competencies: new Set() })
  })

  it('returns to the first page when search, sorting or page size changes', () => {
    const filters = state()
    for (const update of [
      () => filters.setQuery('модель'),
      () => filters.setSort('created_asc'),
      () => filters.toggleIsRelevanceSort(true),
      () => filters.setLimit(10),
    ]) {
      filters.setPage(4)
      update()
      expect(state().page).toBe(1)
    }

    expect(state()).toMatchObject({ query: 'модель', sort: 'created_asc', isRelevanceSort: true, limit: 10 })
    filters.toggleIsRelevanceSort()
    expect(state().isRelevanceSort).toBe(false)
  })

  it('keeps pagination on repeated values and clears the active filters on reset', () => {
    const filters = state()
    filters.toggleTag('robotics')
    filters.toggleIsRelevanceSort(true)
    filters.setQuery('модель')
    filters.setPage(4)
    filters.setQuery('модель')
    filters.setLimit(20)
    filters.setSort('created_desc')
    filters.toggleIsRelevanceSort(true)
    expect(state().page).toBe(4)

    filters.reset()
    expect(state()).toMatchObject({ tags: new Set(), query: '', page: 1, isRelevanceSort: false })
  })
})
