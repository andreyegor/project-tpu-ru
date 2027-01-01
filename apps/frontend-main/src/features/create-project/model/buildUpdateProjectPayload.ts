import type { CreateProjectDto, ProjectCardData } from '@/entities/project'
import { mapDateToBackendString } from '@/shared/lib/date'

type RoleWithOptionalId = CreateProjectDto['roles'][number] & { roleId?: string }

const normalizePlatformLinks = (
  links?: { platformId: string; name?: string; url: string }[]
) =>
  (links ?? []).map(({ platformId, name, url }) => ({
    platformId,
    name: name ?? '',
    url,
  }))

const normalizeCheckpoints = (checkpoints?: { title: string; deadline: string }[]) =>
  (checkpoints ?? [])
    .map(({ title, deadline }) => ({ title, deadline }))
    .filter((c, index, all) => all.findIndex(x => x.title === c.title && x.deadline === c.deadline) === index)
    .sort((a, b) => a.deadline.localeCompare(b.deadline) || a.title.localeCompare(b.title))

const normalizeRoles = (roles: { roleTypeId: string; placesCount: number; minPlacesCount: number; skillIds: string[] }[]) =>
  roles
    .map(role => ({
      roleTypeId: role.roleTypeId,
      placesCount: role.placesCount,
      minPlacesCount: role.minPlacesCount,
      skillIds: [...new Set(role.skillIds)].sort(),
    }))
    .sort((a, b) => a.roleTypeId.localeCompare(b.roleTypeId) || a.placesCount - b.placesCount || a.minPlacesCount - b.minPlacesCount)

const isDeepEqual = (a: unknown, b: unknown): boolean => JSON.stringify(a) === JSON.stringify(b)

/**
 * Builds a minimal PATCH payload containing only fields that actually changed
 * relative to the original project. Prevents sending unchanged restricted fields
 * (e.g. `roles`, `tagIds`) that cause 403 FORBIDDEN_EDIT_FIELD for mentors.
 */
export function buildUpdateProjectPayload(
  nextDto: CreateProjectDto,
  originalProject: ProjectCardData,
  editOriginalRoles: { roleId: string; roleTypeId?: string }[] = []
): Record<string, unknown> {
  const payload: Record<string, unknown> = {}

  if (nextDto.meta.title !== originalProject.meta.title) {
    payload.title = nextDto.meta.title
  }

  if (nextDto.meta.description !== originalProject.meta.description) {
    payload.description = nextDto.meta.description
  }

  if (nextDto.type !== originalProject.type) {
    payload.type = nextDto.type
  }

  if (nextDto.userPartnerId != null) {
    if (nextDto.userPartnerId !== originalProject.partner.userPartnerId) {
      payload.userPartnerId = nextDto.userPartnerId
    }
  } else if (originalProject.partner.userPartnerId != null || nextDto.partnerId !== originalProject.partner.id) {
    payload.partnerId = nextDto.partnerId
  }

  if (nextDto.checkpoints !== originalProject.checkpoints.id) {
    payload.checkpoints = nextDto.checkpoints
  }

  const originalCheckpoints = normalizeCheckpoints(
    originalProject.checkpoints.checkpoints.map(c => ({
      title: c.title,
      deadline: mapDateToBackendString(c.deadline),
    }))
  )
  const nextCheckpoints = normalizeCheckpoints(nextDto.customCheckpoints)
  if (!isDeepEqual(nextCheckpoints, originalCheckpoints)) {
    payload.customCheckpoints = nextDto.customCheckpoints ?? []
  }

  if (!isDeepEqual(nextDto.prdMeta, originalProject.prdMeta)) {
    payload.prdMeta = nextDto.prdMeta
  }

  if (nextDto.primaryTagId !== originalProject.primaryTag.id) {
    payload.primaryTagId = nextDto.primaryTagId
  }

  const originalTagIds = [...new Set(originalProject.tags.map(t => t.id).filter(id => id !== originalProject.primaryTag.id))].sort()
  const nextTagIds = [...new Set(nextDto.tagIds.filter(id => id !== nextDto.primaryTagId))].sort()
  if (!isDeepEqual(nextTagIds, originalTagIds)) {
    payload.tagIds = nextTagIds
  }

  const originalRolesNormalized = normalizeRoles(
    originalProject.roles.map(role => ({
      roleTypeId: role.roleTypeId ?? role.roleId,
      placesCount: role.placesCount,
      minPlacesCount: role.minPlacesCount,
      skillIds: role.skills.map(s => s.skillId),
    }))
  )
  const nextRolesNormalized = normalizeRoles(nextDto.roles)
  if (!isDeepEqual(nextRolesNormalized, originalRolesNormalized)) {
    const usedIds = new Set<string>()
    payload.roles = nextDto.roles.map<RoleWithOptionalId>(role => {
      const match = editOriginalRoles.find(r => r.roleTypeId === role.roleTypeId && !usedIds.has(r.roleId))
      if (match) {
        usedIds.add(match.roleId)
        return { ...role, roleId: match.roleId }
      }
      return role
    })
  }

  if (!isDeepEqual(normalizePlatformLinks(nextDto.repository), normalizePlatformLinks(originalProject.repository))) {
    payload.repository = nextDto.repository ?? []
  }

  if (!isDeepEqual(normalizePlatformLinks(nextDto.taskTracker), normalizePlatformLinks(originalProject.taskTracker))) {
    payload.taskTracker = nextDto.taskTracker ?? []
  }

  const originalOtherLinks = [...(originalProject.otherPlatforms ?? []), ...(originalProject.designEnvironment ?? [])].filter(
    (link, index, links) => links.findIndex(item => item.platformId === link.platformId && item.url === link.url) === index
  )
  if (!isDeepEqual(normalizePlatformLinks(nextDto.otherPlatforms), normalizePlatformLinks(originalOtherLinks))) {
    payload.otherPlatforms = nextDto.otherPlatforms ?? []
  }

  // UpdateProjectRequest на сервере декодируется по дискриминатору "type".
  // При непустом PATCH-запросе передаём актуальный тип всегда.
  if (Object.keys(payload).length > 0) {
    payload.type = nextDto.type
  }

  return payload
}
