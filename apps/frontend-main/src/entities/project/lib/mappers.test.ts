import { expect, it } from 'vitest'
import { mapProjectDtoToEntity } from './mappers'
import type { ProjectDto } from '../model/types'

it('normalizes project DTO data used for recruitment and checkpoint dates', () => {
  const dto: ProjectDto = {
    id: 'project',
    ownerId: 3,
    tags: [{ tagId: 'react', tagName: 'React', groupId: 'tech' }],
    primaryTag: { tagId: 'web', tagName: 'Web', groupId: 'direction' },
    partner: { projectPartnerId: 'partner', name: 'TPU' },
    status: 'Recruiting',
    meta: { title: 'Frontend', description: '' },
    checkpoints: {
      id: 'regular',
      name: 'Checkpoints',
      checkpoints: [{ title: 'Finish', deadline: '2026-04-02T12:00:00Z' }],
    },
    customCheckpoints: [{ title: 'Start', deadline: '2026-04-01T12:00:00Z' }],
    roles: [{
      roleId: 'role',
      roleType: { id: 'developer', name: 'Developer' },
      places: [12, 30],
      placesCount: 3,
      minPlacesCount: 1,
      skills: [{ skillId: 'js', skillName: 'JavaScript' }],
      meta: { description: 'Build the UI' },
    }],
    prdMeta: { projectGoal: 'Build a showcase' },
    isLikedByMe: true,
  }

  expect(mapProjectDtoToEntity(dto)).toMatchObject({
    type: 'Case',
    tags: [{ id: 'react', name: 'React', groupId: 'tech' }],
    partner: { id: 'partner', name: 'TPU', profilePicture: '' },
    checkpoints: {
      id: 'regular',
      title: 'Checkpoints',
      checkpoints: [
        { title: 'Start', deadline: new Date('2026-04-01T12:00:00Z') },
        { title: 'Finish', deadline: new Date('2026-04-02T12:00:00Z') },
      ],
    },
    roles: [{
      roleId: 'role',
      roleTypeId: 'developer',
      places: 2,
      placeUserIds: [12, 30],
      meta: { name: 'Developer', description: 'Build the UI' },
    }],
    isLiked: true,
    liked: true,
  })
})
