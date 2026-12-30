export { customerIds, customerKey } from './model/customer'
export { typeProjectsLabel } from './ui/project-format-badge/typeProjectsLabel'
export {
  CompletedProjects,
  GradingStatus,
  NoProjectsFallback,
  NoRecruitingBlock,
  ProjectCardHeader,
  ProjectCardHorizontal,
  ProjectCardTeam,
  ProjectCardVertical,
  ProjectInfo,
  ProjectInnerStatus,
  ProjectModerationStatus,
  ProjectPublicStatusLabel,
  ProjectReviewComment,
} from './ui'
export type {
  CreateProjectDto,
  CreateProjectRequestType,
  GetProjectsQueryParams,
  GetProjectsResponse,
  GradingState,
  PrdMeta,
  ProjectCardData,
  ProjectFormat,
  ProjectSprint,
  ProjectStatus,
  ProjectTimesheetSummaryResponse,
  SprintGradingStatus,
  SprintHoursBatch,
} from './model/types'
export {
  projectApi,
  projectQueryKeys,
  useAppliedProjects,
  useCreateProject,
  useCuratedProjects,
  useDeleteDraft,
  useLikedProjects,
  useManagedProjects,
  useParticipatingProjects,
  useProjectDetails,
  useProjectDraft,
  useProjectReview,
  useProjects,
  useProjectSprints,
  useProjectTeam,
  useProjectTimesheetSummary,
  useRemoveTeamMember,
  useSaveDraft,
  useSetProjectStatus,
  useSprintsGradingStatus,
  useSubmitSprintHours,
  useUpdateProject,
} from './api'
export { getProjectFormatTranslation } from './lib/translations'
export { getProjectDates } from './lib/getProjectDates'
export { getMemberRoleName } from './lib/getMemberRoleName'
export { mapDraftToProjectCardData } from './lib/mapDraftToProjectCardData'
export { calculateProjectDraftProgress, getDraftProgress } from './model/draftProgress'
export type { ProjectDraft, ProjectDraftProgress, ProjectDraftResponse } from './model/draft'
export { PROJECT_FORMATS } from './model/constants'
export { getProjectPlural, getScorePlural, getScoreWord } from './lib/plurals'
export { getProjectTagBackground } from './lib/getProjectTagBackground'
export {
  getPublicProjectStatus,
  hasFreePlaces,
  hasFreePlace,
  isActiveParticipatingProject,
} from './lib/publicStatus'
export { useIsInOtherProject, useProjectLimitReached } from './model/participation'
export { useProjectGrading, type ProjectGradingResult } from './model/useProjectGrading'
export { getStudentProjectHours } from './lib/timesheet'
export {
  ALLOWED_COURSES_BY_PROJECT_TYPE,
  isProjectCourseEligible,
  getCourseRestrictionText
} from './lib/courseEligibility'
