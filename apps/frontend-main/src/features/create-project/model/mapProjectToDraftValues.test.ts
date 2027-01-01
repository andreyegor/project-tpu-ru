import { expect, it } from 'vitest'
import { mapDraftToProjectCardData } from '@/entities/project'
import { mapProjectToDraftValues } from './mapProjectToDraftValues'

it('restores an existing project with unique checkpoints and platform links', () => {
  const project = mapDraftToProjectCardData({
    type: 'Study',
    partnerId: 'partner1',
    checkpoints: 'group',
    roles: [{ roleTypeId: 'developer', placesCount: 1, skills: [{ id: 'js', skillName: 'JavaScript' }] }],
  })
  if (!project) throw new Error('Expected a project fixture')

  const checkpoint = { title: 'Demo', deadline: new Date(2026, 2, 3, 12) }
  const otherPlatform = { platformId: 'design', name: 'Design', url: 'https://example.com/design' }
  const restored = mapProjectToDraftValues({
    ...project,
    roles: [{ ...project.roles[0], roleId: 'project-role', roleTypeId: 'developer' }],
    checkpoints: { ...project.checkpoints, checkpoints: [checkpoint, checkpoint] },
    repository: [{ platformId: 'code', name: 'Code', url: 'https://example.com/code' }],
    otherPlatforms: [otherPlatform],
    designEnvironment: [otherPlatform],
  })

  expect(restored.checkpoints).toBe('group')
  expect(restored.customCheckpoints).toEqual([{ title: 'Demo', deadline: '2026-03-03' }])
  expect(restored.links).toEqual([
    { platformId: 'code', name: 'Code', category: 'Repository', link: 'https://example.com/code' },
    { platformId: 'design', name: 'Design', category: 'OtherPlatforms', link: 'https://example.com/design' },
  ])
  expect(restored.roles).toMatchObject([{ roleTypeId: 'developer', skills: [{ id: 'js', skillName: 'JavaScript' }] }])
  expect(restored.currentStep).toBe(1)
  expect(restored.highestStep).toBe(5)
  expect(restored.progress.steps[1]).toBe(100)
})

it.each([
  { key: '12345678', userPartnerId: undefined },
  { key: 'user:12345678', userPartnerId: 12345678 },
])('keeps the type, ID and name of $key when reopening a draft', ({ key, userPartnerId }) => {
  const project = mapDraftToProjectCardData({
    type: 'Study',
    partnerId: key,
    extraFieldsForAll: { partnerName: 'Иван Петров' },
  })
  if (!project) throw new Error('Expected a project fixture')
  expect(project.partner).toMatchObject({ id: '12345678', userPartnerId, name: 'Иван Петров' })
  const restored = mapProjectToDraftValues(project)
  expect(restored.partnerId).toBe(key)
  expect(restored.extraFieldsForAll?.partnerName).toBe('Иван Петров')
})
