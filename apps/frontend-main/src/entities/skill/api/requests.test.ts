import { beforeEach, describe, expect, it, vi } from 'vitest'
import { getSkills } from './requests'

const { mockGet } = vi.hoisted(() => ({
  mockGet: vi.fn(),
}))

vi.mock('@/shared/api', () => ({
  api: {
    get: mockGet,
  },
}))

describe('getSkills pagination', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('fetches subsequent pages until a page returns fewer than 100 items', async () => {
    const firstPage = Array.from({ length: 100 }, (_, i) => ({
      skillId: `s-${i}`,
      skillName: `Skill ${i}`,
      roleType: { id: 'ml', name: 'ML' },
    }))
    const secondPage = [
      {
        skillId: 's-100',
        skillName: 'PyTorch',
        roleType: { id: 'ml', name: 'ML' },
      },
    ]

    mockGet
      .mockResolvedValueOnce({ data: firstPage })
      .mockResolvedValueOnce({ data: secondPage })

    const skills = await getSkills()
    expect(skills).toHaveLength(101)
    expect(mockGet).toHaveBeenCalledTimes(2)
    expect(mockGet.mock.calls[0]?.[1]).toEqual({
      params: { query: '', offset: 0, limit: 100 },
    })
    expect(mockGet.mock.calls[1]?.[1]).toEqual({
      params: { query: '', offset: 100, limit: 100 },
    })
  })
})
