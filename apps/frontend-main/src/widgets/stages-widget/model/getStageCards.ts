import { countActionableApplications, type Application } from '@/entities/application'
import { hasFreePlaces, isActiveParticipatingProject, type GetProjectsResponse, type ProjectCardData } from '@/entities/project'
import type { UserSwitchableRole } from '@/entities/user'

export interface StagesData {
  type: 'projects' | 'feedback' | 'likes' | 'moderator-projects' | 'moderator-requests' | 'curator-projects' | 'curator-requests'
  count: number
  snippet?: string
  notification?: boolean
}

interface StagesCounts {
  participating: number
  participatingSnippet: string
  studentApplications: number
  studentApplicationsSnippet: string
  liked: number
  likedSnippet: string
  managed: number
  managedSnippet: string
  curatorApplications: number
  curatorApplicationsSnippet: string
  pending: number
  moderatorSnippet: string
  canManageComplaints?: boolean
  pendingComplaints?: number
  complaintsSnippet?: string
}

const pluralizeWord = (count: number, one: string, few: string, many: string): string => {
  const mod10 = count % 10
  const mod100 = count % 100

  if (mod100 >= 11 && mod100 <= 19) {
    return many
  }
  if (mod10 === 1) {
    return one
  }
  if (mod10 >= 2 && mod10 <= 4) {
    return few
  }
  return many
}

const getStagesData = (roleType: UserSwitchableRole['type'], counts: StagesCounts): StagesData[] => {
  switch (roleType) {
    case 'Student':
      return [
        {
          type: 'projects',
          count: counts.participating,
          snippet: counts.participatingSnippet
        },
        {
          type: 'feedback',
          count: counts.studentApplications,
          snippet: counts.studentApplicationsSnippet
        },
        {
          type: 'likes',
          count: counts.liked,
          snippet: counts.likedSnippet
        }
      ]
    case 'Curator':
      return [
        {
          type: 'curator-projects',
          count: counts.managed,
          snippet: counts.managedSnippet
        },
        {
          type: 'curator-requests',
          count: counts.curatorApplications,
          snippet: counts.curatorApplicationsSnippet
        }
      ]
    case 'Moderator':
      return [
        {
          type: 'moderator-projects',
          count: counts.pending,
          snippet: counts.moderatorSnippet
        },
        ...(counts.canManageComplaints
          ? [
              {
                type: 'moderator-requests' as const,
                count: counts.pendingComplaints ?? 0,
                snippet: counts.complaintsSnippet ?? 'все разобраны'
              }
            ]
          : [])
      ]
    default:
      return []
  }
}

interface StagesInput {
  participatingData?: GetProjectsResponse
  applicationsData?: { applications: Application[] }
  likedData?: GetProjectsResponse
  managedData?: GetProjectsResponse
  managedProjectsList: ProjectCardData[]
  allProjects?: ProjectCardData[]
  applicationQueries: { data?: { applications: Application[] } }[]
  pendingProjectsData?: GetProjectsResponse
  canManageComplaints?: boolean
  pendingComplaintsTotal?: number
}

export const getStageCards = (roleType: UserSwitchableRole['type'], {
  participatingData,
  applicationsData,
  likedData,
  managedData,
  managedProjectsList,
  allProjects,
  applicationQueries,
  pendingProjectsData,
  canManageComplaints,
  pendingComplaintsTotal,
}: StagesInput): StagesData[] => {
  // Student metrics & snippets
  // total с API может включать архив — для «есть активный» смотрим только живые.
  const participatingProjects = participatingData?.projects ?? []
  const participatingCount = participatingProjects.filter(isActiveParticipatingProject).length

  let participatingSnippet: string
  if (participatingProjects.length === 0) {
    participatingSnippet = 'нет завершённых'
  } else if (participatingCount > 0) {
    participatingSnippet = `${participatingCount} ${pluralizeWord(participatingCount, 'активный', 'активных', 'активных')}`
  } else {
    participatingSnippet = 'все завершены'
  }

  const activeStudentApplications = (applicationsData?.applications ?? []).filter(
    app => app.applicationType === 'Application' && app.status === 'pending'
  )
  const studentApplicationsCount = activeStudentApplications.length
  let studentApplicationsSnippet: string
  if (studentApplicationsCount === 0) {
    studentApplicationsSnippet = 'нет оставленных'
  } else if (studentApplicationsCount >= 5) {
    studentApplicationsSnippet = 'достигнут лимит'
  } else {
    const remaining = 5 - studentApplicationsCount
    studentApplicationsSnippet = `ещё ${remaining} ${remaining === 1 ? 'доступен' : 'доступно'}`
  }

  const likedCount = likedData?.total ?? likedData?.projects?.length ?? 0
  const likedProjects = likedData?.projects ?? []
  const actualLikedCount = likedProjects.filter(
    p => (p.status === 'Recruiting' || p.status === 'InProgress' || (p.status as string) === 'Active') && hasFreePlaces(p)
  ).length

  let likedSnippet: string
  if (likedCount === 0) {
    likedSnippet = 'нет отмеченных'
  } else if (actualLikedCount === 0) {
    likedSnippet = 'нет актуальных'
  } else {
    likedSnippet = `${actualLikedCount} ${pluralizeWord(actualLikedCount, 'актуален', 'актуальны', 'актуальных')}`
  }

  // Curator metrics & snippets — только активные managed-проекты.
  const allManagedCount = managedData?.projects?.length ?? 0
  const managedCount = managedProjectsList.length
  const recruitingManagedCount = managedProjectsList.filter(
    p => p.status === 'Recruiting' || (p.status === 'RecruitmentCompleted' && hasFreePlaces(p))
  ).length
  const inProgressManagedCount = managedProjectsList.filter(
    p => p.status === 'InProgress' || (p.status === 'RecruitmentCompleted' && !hasFreePlaces(p))
  ).length
  const pendingManagedCount = managedProjectsList.filter(
    p => p.status === 'Pending' || p.status === 'NeedsRework'
  ).length

  let managedSnippet: string
  if (allManagedCount === 0) {
    managedSnippet = 'нет созданных'
  } else if (managedCount === 0) {
    managedSnippet = 'все завершены'
  } else if (recruitingManagedCount > 0 || inProgressManagedCount > 0) {
    const parts: string[] = []
    if (recruitingManagedCount > 0) parts.push(`${recruitingManagedCount} в наборе`)
    if (inProgressManagedCount > 0) parts.push(`${inProgressManagedCount} в работе`)
    managedSnippet = parts.join(', ')
  } else if (pendingManagedCount > 0) {
    managedSnippet = 'ожидают модерации'
  } else {
    managedSnippet = 'все завершены'
  }

  // Заявки только с проектов на этапе набора и только те, что видны в панели откликов.
  const occupyingProjects = allProjects ?? managedProjectsList
  const curatorApplicationsCount = managedProjectsList.reduce((sum, project, index) => {
    if (project.status !== 'Recruiting' && project.status !== 'RecruitmentCompleted') {
      return sum
    }
    return sum + countActionableApplications({
      roles: project.roles,
      applications: applicationQueries[index]?.data?.applications,
      projects: occupyingProjects,
    })
  }, 0)
  const curatorApplicationsSnippet = curatorApplicationsCount === 0 ? 'нет заявок' : 'ждут рассмотрения'

  // Moderator metrics & snippets
  const pendingCount = pendingProjectsData?.total ?? pendingProjectsData?.projects?.length ?? 0
  const moderatorSnippet = pendingCount === 0 ? 'все проверены' : 'ожидают проверки'
  const pendingComplaints = pendingComplaintsTotal ?? 0
  const complaintsSnippet = pendingComplaints === 0 ? 'все разобраны' : 'ожидают разбора'

  return getStagesData(roleType, {
    participating: participatingCount,
    participatingSnippet,
    studentApplications: studentApplicationsCount,
    studentApplicationsSnippet,
    liked: likedCount,
    likedSnippet,
    managed: managedCount,
    managedSnippet,
    curatorApplications: curatorApplicationsCount,
    curatorApplicationsSnippet,
    pending: pendingCount,
    moderatorSnippet,
    canManageComplaints,
    pendingComplaints,
    complaintsSnippet
  })
}
