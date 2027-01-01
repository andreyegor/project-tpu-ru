import { describe, expect, it } from 'vitest'
import { mapDraftToProjectCardData } from './mapDraftToProjectCardData'

describe('mapDraftToProjectCardData', () => {
  it('returns no card for missing or empty drafts', () => {
    expect(mapDraftToProjectCardData(undefined)).toBeNull()
    expect(mapDraftToProjectCardData({ data: {}, updatedAt: '2026-03-03' })).toBeNull()
  })

  it('maps saved values to the card shape', () => {
    const deadline = '2026-03-03T12:00:00Z'
    const card = mapDraftToProjectCardData({
      updatedAt: deadline,
      data: {
        type: 'Real',
        partnerId: 'partner1',
        primaryTag: 'primary',
        extraFieldsForAll: { partnerName: 'TPU', primaryTagName: 'Web', tags: ['React'] },
        meta: { title: 'Project' },
        checkpoints: 'group',
        customCheckpoints: [{ title: 'Demo', deadline }],
        roles: [{ roleTypeId: 'dev', placesCount: 3, skills: [{ id: 'js', skillName: 'JavaScript' }] }],
      },
    })

    expect(card).toMatchObject({
      type: 'Real',
      status: 'Pending',
      primaryTag: { id: 'primary', name: 'Web' },
      tags: [{ id: 'draft-tag-0', name: 'React' }],
      partner: { id: 'partner1', name: 'TPU' },
      meta: { title: 'Project', description: '' },
      checkpoints: { id: 'group', checkpoints: [{ title: 'Demo', deadline: new Date(deadline) }] },
      roles: [{
        roleId: 'dev',
        placesCount: 3,
        placeUserIds: [],
        skills: [{ skillId: 'js', skillName: 'JavaScript' }],
      }],
    })
  })

  it.each(['user:1e2', { value: 'old-format' }])('ignores a malformed customer key %j without looking up an organization', partnerId => {
    const card = mapDraftToProjectCardData({
      data: { partnerId, extraFieldsForAll: { partnerName: 'Old name' } },
      updatedAt: '2026-03-03',
    })
    expect(card?.partner).toMatchObject({ id: '', name: '', userPartnerId: undefined })
  })

  it('handles old drafts with a checkpoint list in the checkpoints field', () => {
    expect(mapDraftToProjectCardData({
      data: { customCheckpoints: '', checkpoints: [{ title: 'Kickoff', deadline: '2026-03-03' }] },
      updatedAt: '2026-03-03T12:00:00Z',
    })).toMatchObject({
      type: 'Study',
      meta: { title: 'Черновик проекта' },
      checkpoints: { id: 'draft-checkpoints', checkpoints: [{ title: 'Kickoff', deadline: new Date(2026, 2, 3) }] },
    })
  })
})
