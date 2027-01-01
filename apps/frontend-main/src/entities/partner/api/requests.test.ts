import { describe, expect, it, vi } from 'vitest'
import { getPartners } from './requests'

const api = vi.hoisted(() => ({ get: vi.fn() }))
vi.mock('@/shared/api', () => ({ api }))
vi.mock('@/shared/config', () => ({ ENDPOINTS: { PARTNERS: '/partners' } }))

describe('project customer organization search', () => {
  it('fetches the next page by the number of records returned and preserves namesakes', async () => {
    api.get.mockResolvedValueOnce({ data: {
      partners: [{ id: 'partner1', name: 'ТПУ' }, { id: 'partner2', name: 'ТПУ' }],
      offset: 20, total: 25,
    } })
    await expect(getPartners('ТПУ', 20)).resolves.toEqual({
      partners: [
        { id: 'partner1', name: 'ТПУ', profilePicture: '' },
        { id: 'partner2', name: 'ТПУ', profilePicture: '' },
      ],
      nextOffset: 22,
    })
    expect(api.get).toHaveBeenCalledWith('/partners', { params: { query: 'ТПУ', offset: 20, limit: 20 } })
  })

  it('treats a missing list as empty and stops pagination', async () => {
    api.get.mockResolvedValueOnce({ data: { offset: 20, total: 20 } })
    await expect(getPartners('ТПУ', 20)).resolves.toEqual({ partners: [], nextOffset: undefined })
  })
})
