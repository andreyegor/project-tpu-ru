import { expect, it } from 'vitest'
import { getSortedTags } from './getSortedTags'

it('places the exact primary tag first and preserves the order of other tags', () => {
  const primary = { id: 'web', name: 'Web', groupId: 'direction' }
  const react = { id: 'react', name: 'React', groupId: 'tool' }
  const typescript = { id: 'ts', name: 'TypeScript', groupId: 'tool' }
  const tags = [react, { ...primary, name: 'Old label' }, typescript, primary]

  expect(getSortedTags(tags, primary)).toEqual([primary, react, typescript])
  expect(getSortedTags([], primary)).toEqual([primary])
  expect(tags).toHaveLength(4)
})
