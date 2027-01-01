import {
  getProjectDates,
  isActiveParticipatingProject,
  type ProjectCardData,
} from '@/entities/project'
import type { User } from '@/entities/user'

type ProjectInfo = {
  project: ProjectCardData
  competencyId: string
}

export type ArchiveGradeFilter = number | 'other'

type FilteredProjects = {
  activeProjects: ProjectInfo[]
  archivedProjects: ProjectInfo[]
  hasUndatedArchived: boolean
}

const findCompetenceId = (project: ProjectCardData, studentId: string): string => {
  for (const role of project.roles) {
    if (role.placeUserIds.some(id => String(id) === studentId)) {
      return role.roleTypeId || role.roleId
    }
  }
  return project.roles[0]?.roleTypeId || project.roles[0]?.roleId || ''
}

const getAcademicYear = (date: Date): number =>
  date.getFullYear() - (date.getMonth() <= 6 ? 1 : 0)

export const getFilteredProjects = (
  projects: ProjectCardData[],
  student: Pick<User, 'id' | 'grade'>,
  grade: ArchiveGradeFilter,
  maxGrade?: number
): FilteredProjects => {
  const activeProjects: ProjectInfo[] = []
  const archivedProjects: ProjectInfo[] = []
  let hasUndatedArchived = false

  const currentYear = getAcademicYear(new Date())
  const upperGrade = maxGrade ?? student.grade ?? 6

  projects.forEach(project => {
    // NotImplemented / Completed / Archived / Rejected — не активные.
    if (isActiveParticipatingProject(project)) {
      const competencyId = findCompetenceId(project, student.id)
      activeProjects.push({ project, competencyId })
      return
    }

    const { opening } = getProjectDates(project.checkpoints.checkpoints)
    const projectGrade = student.grade && opening
      ? student.grade + getAcademicYear(opening) - currentYear
      : null
    const hasValidGrade = projectGrade !== null && projectGrade >= 1 && projectGrade <= upperGrade

    if (!hasValidGrade) {
      hasUndatedArchived = true
      if (grade === 'other') {
        archivedProjects.push({ project, competencyId: findCompetenceId(project, student.id) })
      }
      return
    }

    if (grade === projectGrade) {
      archivedProjects.push({ project, competencyId: findCompetenceId(project, student.id) })
    }
  })

  return { activeProjects, archivedProjects, hasUndatedArchived }
}
