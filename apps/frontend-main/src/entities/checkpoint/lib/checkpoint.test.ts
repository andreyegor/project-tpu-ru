import { afterEach, describe, expect, it, vi } from 'vitest'
import { getDaysUntilCheckpoint, isCheckpointPassed } from './checkpointDates'
import { mapCheckpointGroupDto, mapCheckpointGroupToDto } from './mappers'

afterEach(() => {
  vi.useRealTimers()
})

describe('checkpoint dates', () => {
  it('rounds the remaining fraction of a day up', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-03-01T12:00:00Z'))
    const deadline = new Date('2026-03-03T00:00:00Z')
    expect(getDaysUntilCheckpoint({ title: 'Demo', deadline })).toBe(2)
    expect(isCheckpointPassed({ title: 'Demo', deadline })).toBe(false)
  })

  it('marks a checkpoint as passed from its deadline', () => {
    vi.useFakeTimers()
    const deadline = new Date('2026-03-03T12:00:00Z')
    vi.setSystemTime(deadline)
    expect(getDaysUntilCheckpoint({ title: 'Demo', deadline })).toBe(0)
    expect(isCheckpointPassed({ title: 'Demo', deadline })).toBe(true)
    expect(getDaysUntilCheckpoint()).toBeNull()
    expect(isCheckpointPassed()).toBe(false)
  })
})

it('round-trips checkpoint groups and accepts an empty DTO', () => {
  const group = {
    id: 'spring',
    title: 'Spring',
    checkpoints: [{ title: 'Demo', deadline: new Date(2026, 2, 3, 12) }],
  }
  const dto = mapCheckpointGroupToDto(group)

  expect(dto).toEqual({ id: 'spring', name: 'Spring', checkpoints: [{ title: 'Demo', deadline: '2026-03-03' }] })
  expect(mapCheckpointGroupDto(dto)).toEqual({
    ...group,
    checkpoints: [{ title: 'Demo', deadline: new Date(2026, 2, 3) }],
  })
  expect(mapCheckpointGroupDto({})).toEqual({ id: '', title: '', checkpoints: [] })
})
