import type { Project, ProjectStatus } from '@/entities/project'
import { getHighestRole, ROLES_TRANSLATIONS, type UserBase } from '@/entities/user'

export type ParticipantStatus = 'without_project' | 'in_team'

export type ParticipantProjectMembership = {
  projectId: string
  projectTitle: string
  projectStatus: ProjectStatus
  roleName: string
}

export type ParticipantRow = {
  user: UserBase
  status: ParticipantStatus
  isStudent: boolean
  projects: ParticipantProjectMembership[]
}

const ACTIVE_PROJECT_STATUSES: ReadonlySet<ProjectStatus> = new Set([
  'recruiting',
  'recruitmentcompleted',
  'inprogress',
  'pending',
  'needsrework',
  'active',
  'approved'
])

export function buildParticipantsReport(
  users: UserBase[],
  projects: Project[]
): ParticipantRow[] {
  const membershipsByUser = new Map<string, ParticipantProjectMembership[]>()
  const seenKeysByUser = new Map<string, Set<string>>()

  for (const project of projects) {
    if (!ACTIVE_PROJECT_STATUSES.has(project.status)) continue

    for (const role of project.roles ?? []) {
      const roleName = role.roleType.name || 'Участник'

      for (const studentId of role.studentIds) {
        let seen = seenKeysByUser.get(studentId)
        if (!seen) {
          seen = new Set<string>()
          seenKeysByUser.set(studentId, seen)
        }

        const dedupeKey = `${project.id}::${roleName}`
        if (seen.has(dedupeKey)) continue
        seen.add(dedupeKey)

        let list = membershipsByUser.get(studentId)
        if (!list) {
          list = []
          membershipsByUser.set(studentId, list)
        }

        list.push({
          projectId: project.id,
          projectTitle: project.meta.title,
          projectStatus: project.status,
          roleName
        })
      }
    }
  }

  const rows: ParticipantRow[] = users.map(user => {
    const userProjects = membershipsByUser.get(user.id) ?? []
    const isStudent = user.roles.some(role => role.type === 'Student')

    return {
      user,
      status: userProjects.length > 0 ? 'in_team' : 'without_project',
      isStudent,
      projects: userProjects
    }
  })

  rows.sort((a, b) => {
    if (a.status !== b.status) {
      return a.status === 'without_project' ? -1 : 1
    }
    return a.user.meta.name.localeCompare(b.user.meta.name, 'ru')
  })

  return rows
}

function escapeCsvCell(value: string): string {
  const normalized = value.replace(/\r?\n/g, ' ')
  if (normalized.includes(';') || normalized.includes('"')) {
    return `"${normalized.replace(/"/g, '""')}"`
  }
  return normalized
}

export function exportParticipantsCsv(rows: ParticipantRow[]): void {
  const header = ['ФИО', 'Email', 'Роль', 'Статус', 'Проекты и роли']

  const lines = rows.map(row => {
    const highestRole = ROLES_TRANSLATIONS[getHighestRole(row.user.roles).type]
    const statusLabel = row.status === 'in_team' ? 'В команде' : 'Без проекта'
    const projectsText =
      row.projects.length > 0
        ? row.projects.map(p => `${p.projectTitle} (${p.roleName})`).join(', ')
        : '—'

    return [
      escapeCsvCell(row.user.meta.name),
      escapeCsvCell(row.user.email),
      escapeCsvCell(highestRole),
      escapeCsvCell(statusLabel),
      escapeCsvCell(projectsText)
    ].join(';')
  })

  const csvContent = `\uFEFF${[header.join(';'), ...lines].join('\r\n')}`
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)

  const today = new Date().toISOString().slice(0, 10)
  const link = document.createElement('a')
  link.href = url
  link.download = `participants-analytics-${today}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}
