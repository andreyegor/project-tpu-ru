import { expect, it } from 'vitest'
import { findPlatformName } from './findPlatformName'

it('finds platforms in different groups and accepts legacy IDs', () => {
  const groups = [
    { category: 'Repository', platforms: [{ category: 'Repository', platformId: 'git', name: 'Git' }] },
    { category: 'TaskTracker', platforms: [{ category: 'TaskTracker', platformId: '', id: 'tracker', name: 'Tracker' }] },
  ] as const

  const platforms = groups.map(group => ({ ...group, platforms: [...group.platforms] }))
  expect(findPlatformName(platforms, 'git')).toBe('Git')
  expect(findPlatformName(platforms, 'tracker')).toBe('Tracker')
  expect(findPlatformName(platforms, 'missing')).toBe('Unknown')
  expect(findPlatformName(undefined, 'tracker')).toBe('Unknown')
})
