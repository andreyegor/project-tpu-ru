import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ENDPOINTS } from '../config'
import { getLastRefreshSuccessAt, isTerminalRefreshFailure, recordAuthSuccess, refreshSession } from './refreshSession'

const { post } = vi.hoisted(() => ({ post: vi.fn<() => Promise<unknown>>() }))
vi.mock('axios', () => ({ default: { post } }))

beforeEach(() => {
  post.mockReset()
  vi.useFakeTimers()
  vi.setSystemTime(1000)
  recordAuthSuccess()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('session refresh', () => {
  it('coalesces concurrent calls and records success only on completion', async () => {
    let resolveRequest = () => {}
    post.mockImplementation(() => new Promise(resolve => {
      resolveRequest = () => resolve({})
    }))

    const first = refreshSession()
    const second = refreshSession()
    expect(first).toBe(second)
    expect(post).toHaveBeenCalledExactlyOnceWith(
      `${import.meta.env.VITE_API_BASE_URL || ''}${ENDPOINTS.REFRESH}`,
      undefined,
      { withCredentials: true, timeout: 15_000 },
    )
    expect(getLastRefreshSuccessAt()).toBe(1000)

    vi.setSystemTime(2000)
    resolveRequest()
    await first
    expect(getLastRefreshSuccessAt()).toBe(2000)
  })

  it('allows another attempt after rejection without recording the failure as success', async () => {
    const error = new Error('temporary failure')
    post.mockRejectedValueOnce(error).mockResolvedValueOnce({})
    vi.setSystemTime(2000)
    await expect(refreshSession()).rejects.toBe(error)
    expect(getLastRefreshSuccessAt()).toBe(1000)

    vi.setSystemTime(3000)
    await expect(refreshSession()).resolves.toBeUndefined()
    expect(getLastRefreshSuccessAt()).toBe(3000)
    expect(post).toHaveBeenCalledTimes(2)
  })

  it.each([403, 422])('treats status %i as terminal', (status) => {
    expect(isTerminalRefreshFailure({ response: { status } })).toBe(true)
  })

  it.each([undefined, new Error('offline'), { response: { status: 500 } }])('classifies a temporary failure %#', (error) => {
    expect(isTerminalRefreshFailure(error)).toBe(false)
  })
})
