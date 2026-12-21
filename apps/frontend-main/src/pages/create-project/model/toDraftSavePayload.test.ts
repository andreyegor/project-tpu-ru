import { describe, expect, it } from 'vitest'
import { toDraftSavePayload } from './toDraftSavePayload'

describe('project draft payload', () => {
  it('preserves partial input, wizard position and calculated completion', () => {
    const value = { type: 'Study' as const, meta: { title: 'Название проекта', description: '' } }
    expect(toDraftSavePayload(value, 2, 3)).toEqual({
      ...value,
      currentStep: 2,
      highestStep: 3,
      progress: { total: 24, steps: { 1: 100, 2: 20, 3: 0, 4: 0, 5: 0 } },
    })
  })

  it('serializes unchanged input identically and detects navigation as a draft update', () => {
    const initial = JSON.stringify(toDraftSavePayload({}, 1, 2))
    expect(JSON.stringify(toDraftSavePayload({}, 1, 2))).toBe(initial)
    expect(JSON.stringify(toDraftSavePayload({}, 2, 2))).not.toBe(initial)
  })
})
