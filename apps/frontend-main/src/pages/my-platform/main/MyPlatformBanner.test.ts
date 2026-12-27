import { renderToStaticMarkup } from 'react-dom/server'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { getBannerInfo, getBannerStatus } from './MyPlatformBanner'

describe('MyPlatformBanner helpers', () => {
  afterEach(() => {
    vi.useRealTimers()
  })

  it('handles undefined and empty checkpoints without throwing', () => {
    expect(getBannerInfo(getBannerStatus(undefined), undefined)).toEqual({ title: 'Добро пожаловать!' })
    expect(getBannerInfo(getBannerStatus([]), [])).toEqual({ title: 'Добро пожаловать!' })
  })

  it('returns recruiting before first checkpoint deadline', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-02-01T12:00:00Z'))

    const checkpoints = [
      { title: 'Recruiting end', deadline: new Date('2026-02-10T12:00:00Z') },
      { title: 'Defense', deadline: new Date('2026-05-20T12:00:00Z') }
    ]

    const status = getBannerStatus(checkpoints)
    expect(status).toBe('recruiting')
    const info = getBannerInfo(status, checkpoints)
    expect(info.title).toBe('Набор на проекты открыт!')
    expect(info.description).toContain('сроки отдельных проектов могут отличаться')
    const badgeMarkup = renderToStaticMarkup(info.badgeText)
    expect(badgeMarkup).toContain('До конца набора')
    expect(badgeMarkup).toContain('9 дней')
    expect(badgeMarkup).not.toContain('10 февраля')
  })

  it('returns in-progress between first and last checkpoint deadlines', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-03-01T12:00:00Z'))

    const checkpoints = [
      { title: 'Recruiting end', deadline: new Date('2026-02-10T12:00:00Z') },
      { title: 'Defense', deadline: new Date('2026-05-20T12:00:00Z') }
    ]

    const status = getBannerStatus(checkpoints)
    expect(status).toBe('in-progress')
    expect(getBannerInfo(status, checkpoints).title).toBe('Набор на проекты закончился')
  })

  it('returns ended after last checkpoint deadline', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-06-01T12:00:00Z'))

    const checkpoints = [
      { title: 'Recruiting end', deadline: new Date('2026-02-10T12:00:00Z') },
      { title: 'Defense', deadline: new Date('2026-05-20T12:00:00Z') }
    ]

    const status = getBannerStatus(checkpoints)
    expect(status).toBe('ended')
    expect(getBannerInfo(status, checkpoints).title).toBe('Сезон закончился')
  })
})
