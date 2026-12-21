import { describe, expect, it } from 'vitest'
import { getPaginationRange } from './getPaginationRange'

describe('getPaginationRange', () => {
  it('returns no pages when the result set is empty', () => {
    expect(getPaginationRange(1, 0)).toEqual([])
  })

  it('shows all pages when they fit', () => {
    expect(getPaginationRange(1, 1)).toEqual([1])
    expect(getPaginationRange(5, 7)).toEqual([1, 2, 3, 4, 5, 6, 7])
  })

  it.each([1, 2, 3])('shows the first block around page %s', currentPage => {
    expect(getPaginationRange(currentPage, 12)).toEqual([1, 2, 3, 4, 5, '...', 12])
  })

  it.each([10, 11, 12])('shows the last block around page %s', currentPage => {
    expect(getPaginationRange(currentPage, 12)).toEqual([1, '...', 8, 9, 10, 11, 12])
  })

  it.each([4, 6, 9])('shows both ellipses around a middle page %s', currentPage => {
    expect(getPaginationRange(currentPage, 12)).toEqual([
      1, '...', currentPage - 1, currentPage, currentPage + 1, '...', 12
    ])
  })
})
