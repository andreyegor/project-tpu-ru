import type { PrdMeta, ProjectFormat } from './types'

interface DraftCheckpoint {
  title: string
  deadline?: string
}

export interface ProjectDraftProgress {
  total: number
  steps: Record<1 | 2 | 3 | 4 | 5, number>
}

export interface ProjectDraftValues {
  type?: ProjectFormat
  partnerId?: string
  meta?: { title?: string; description?: string }
  primaryTag?: string
  tags?: string[]
  extraFieldsForAll?: { partnerName?: string; primaryTagName?: string; tags?: string[] }
  checkpoints?: string | DraftCheckpoint[]
  customCheckpoints?: DraftCheckpoint[]
  roles?: {
    roleTypeId?: string
    placesCount?: number
    minPlacesCount?: number
    meta?: { name?: string; description?: string }
    skills?: { id: string; skillName: string }[]
  }[]
  links?: { link?: string }[]
  prdMeta?: Partial<PrdMeta>
  progress?: ProjectDraftProgress
}

export interface ProjectDraftResponse {
  data: Record<string, unknown>
  updatedAt: string
}

export type ProjectDraft = ProjectDraftResponse | ProjectDraftValues | null | undefined

export function readProjectDraftValues(draft: ProjectDraft): ProjectDraftValues | undefined {
  if (!draft) return undefined
  return 'data' in draft ? draft.data as ProjectDraftValues : draft
}
