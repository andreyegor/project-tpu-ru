import type { GradingState, ProjectSprint, SprintGradingStatus } from './types'

export interface ProjectGradingStatus {
  state: GradingState
  unratedCount: number
}

export function resolveProjectGrading(
  sprints: ProjectSprint[],
  gradings: SprintGradingStatus[],
  today: string,
): ProjectGradingStatus {
  if (gradings.some(grade => grade.overallState === 'BlockedOverdue')) {
    return { state: 'BlockedOverdue', unratedCount: 0 }
  }

  const currentSprint =
    sprints.find(s => s.isCurrent) ||
    sprints
      .filter(s => s.startDate <= today)
      .sort((a, b) => a.startDate.localeCompare(b.startDate))
      .pop()

  const currentGrading = gradings.find(g => g.sprintId === currentSprint?.id)
  if (!currentGrading) return { state: 'LockedBeforeMidweek', unratedCount: 0 }

  const state = currentGrading.overallState
  let unratedCount = 0
  const students = currentGrading.students ?? []

  if (students.length > 0) {
    for (const student of students) {
      for (const week of student.weeks ?? []) {
        if (
          week.hours == null &&
          (week.state === 'Open' ||
            week.state === 'WarningNeedsGrading' ||
            week.state === 'DangerNeedsGrading')
        ) {
          unratedCount++
        }
      }
    }
  } else {
    // Фолбэк, если список студентов внутри grading не передан
    unratedCount = state === 'DangerNeedsGrading' ? 10 : 5
  }

  if (unratedCount === 0 && state !== 'LockedBeforeMidweek') {
    return { state: 'Closed', unratedCount: 0 }
  }

  return { state, unratedCount }
}
