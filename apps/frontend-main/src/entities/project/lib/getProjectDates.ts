import type { ProjectCardData } from '../model/types'

type ProjectDates = {
  opening: Date | undefined
  closure: Date | undefined
}

export const getProjectDates = (checkpoints: ProjectCardData['checkpoints']['checkpoints']): ProjectDates => {
  let opening: Date | undefined
  let closure: Date | undefined

  for (const { deadline } of checkpoints) {
    const timestamp = deadline.getTime()
    if (Number.isNaN(timestamp)) continue
    if (!opening || timestamp < opening.getTime()) opening = deadline
    if (!closure || timestamp > closure.getTime()) closure = deadline
  }

  return { opening, closure }
}
