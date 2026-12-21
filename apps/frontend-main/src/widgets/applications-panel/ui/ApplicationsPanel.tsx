import { useMemo, useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import styles from './ApplicationsPanel.module.css'
import { toApplicationsPanelModel } from '../model/toApplicationsPanelModel'
import { ApplicationRoleCard } from './application-role-card/ApplicationRoleCard'
import {
  useApplications,
  updateApplicationStatus,
  createApplication,
  applicationKeys,
  type ApplicationStatus,
} from '@/entities/application'
import { projectQueryKeys, type ProjectCardData, useProjectTeam, useRemoveTeamMember, useProjects } from '@/entities/project'
import { type UserCard, UserRowSkeleton } from "@/entities/user";
import { TeamMemberCard } from './TeamMemberCard'
import { isPseudoRole } from '@/entities/competency';
import { ImageSkeleton } from '@/shared/ui/skeleton'
import { ROUTES } from '@/shared/config'
import { useModalStore } from '@/shared/model'

interface ApplicationsPanelProps {
  project: ProjectCardData
}

export const ApplicationsPanel = ({ project }: ApplicationsPanelProps) => {
  const queryClient = useQueryClient()

  const { data: applicationsData, isLoading } = useApplications({
    mode: 'AsOwner',
    projectId: project.id,
    offset: 0,
    limit: 100,
  })

  const { data: team } = useProjectTeam(project.id)
  const { data: allProjectsData } = useProjects({ limit: 100 })

  const {
    teamUserIds,
    occupiedUserIds,
    applicationsByRole,
    openRoles,
    occupiedRoleItems,
    unassignedTeamMembers,
  } = useMemo(() => toApplicationsPanelModel({
    roles: project.roles,
    team,
    applications: applicationsData?.applications,
    projects: allProjectsData?.projects,
  }), [project.roles, team, applicationsData?.applications, allProjectsData?.projects])

  const navigate = useNavigate()
  const removeTeamMemberMutation = useRemoveTeamMember()
  const { openModal, closeModal } = useModalStore()

  // Одобрение/отклонение меняет состав команды и занятые места, приглашение —
  // тоже: списки participating/applied и деталь проекта (team, roles) обязаны
  // рефетчиться вместе со списком заявок, иначе панель действия и ростер
  // показывают устаревшее состояние до конца сессии.
  const invalidateApplicationScope = useCallback(() => {
    queryClient.invalidateQueries({ queryKey: applicationKeys.lists() })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.lists() })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.participatingList() })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.appliedList() })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.details(project.id) })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.team(project.id) })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.curatedList() })
    queryClient.invalidateQueries({ queryKey: projectQueryKeys.managedList() })
  }, [queryClient, project.id])

  const updateStatusMutation = useMutation({
    mutationFn: ({ applicationId, status }: { applicationId: string; status: ApplicationStatus }) =>
      updateApplicationStatus(applicationId, status),
    onSuccess: invalidateApplicationScope,
  })

  const createInvitationMutation = useMutation({
    mutationFn: ({ roleId, studentId }: { roleId: string; studentId: number }) =>
      createApplication({ roleId, type: 'Invitation', studentId }),
    onSuccess: invalidateApplicationScope,
  })

  const handleAccept = useCallback(
    (applicationId: string) => {
      updateStatusMutation.mutate({ applicationId, status: 'approved' })
    },
    [updateStatusMutation]
  )

  const handleReject = useCallback(
    (applicationId: string) => {
      updateStatusMutation.mutate({ applicationId, status: 'rejected' })
    },
    [updateStatusMutation]
  )

  const handleCancelInvite = useCallback(
    (applicationId: string) => {
      updateStatusMutation.mutate({ applicationId, status: 'cancelled' })
    },
    [updateStatusMutation]
  )

  // Ид заявки, чей статус-запрос сейчас в полёте: кнопки этой строки блокируем,
  // чтобы второй клик не отправил конфликтующий статус (финал решает порядок
  // прихода пакетов на сервер).
  const pendingApplicationId =
    updateStatusMutation.isPending ? updateStatusMutation.variables?.applicationId : undefined

  const handleInvite = useCallback(
    (roleId: string, _roleName: string, user: { id: number; name: string }) => {
      createInvitationMutation.mutate({ roleId, studentId: user.id })
    },
    [createInvitationMutation]
  )

  // На вкладку оценки этого проекта; studentId — чтобы там подсветить строку участника
  const handleScoreMember = useCallback(
    (user: UserCard) => {
      void navigate(`${ROUTES.MANAGE.BASE}?projectId=${project.id}#grades`, {
        state: { projectId: project.id, studentId: String(user.userId) }
      })
    },
    [navigate, project.id]
  )

  const handleRemoveMember = useCallback(
    (user: UserCard) => {
      openModal('EXCLUDE_PARTICIPANT', {
        onConfirm: () => {
          closeModal()
          removeTeamMemberMutation.mutate(
            { projectId: project.id, userId: user.userId },
            {
              onSuccess: invalidateApplicationScope,
            }
          )
        },
        onDecline: () => {
          closeModal()
        },
      })
    },
    [openModal, closeModal, removeTeamMemberMutation, project.id, invalidateApplicationScope]
  )

  return (
    <div className={styles.container}>
      <div className={styles.bigBlock}>
        <div className={styles.mainInfo}>
          <h3>Компетенции проекта</h3>
          <p>Открытые компетенции с входящими заявками от участников</p>
        </div>

        {isLoading ? (
          <div className={styles.competencyList} aria-busy="true">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <ImageSkeleton style={{ height: 120, borderRadius: 16 }} />
              <ImageSkeleton style={{ height: 120, borderRadius: 16 }} />
            </div>
          </div>
        ) : openRoles.length === 0 ? (
          <div className={styles.emptyState}>
            <p>В проекте нет открытых компетенций</p>
          </div>
        ) : (
          <div className={styles.competencyList}>
            {openRoles.map((role, index) => (
              <ApplicationRoleCard
                key={role.roleId}
                index={index}
                role={{
                  roleId: role.roleId,
                  roleName: role.meta.name,
                  minPlacesCount: role.minPlacesCount,
                  skills: role.skills.map((s) => ({
                    id: s.skillId,
                    name: s.skillName,
                  })),
                  totalOccurrences: role.totalOccurrences,
                }}
                occurrenceIndex={role.occurrenceIndex}
                totalOccurrences={role.totalOccurrences}
                applications={applicationsByRole.get(role.roleId) || []}
                pendingApplicationId={pendingApplicationId}
                canInvite={project.status === 'Recruiting'}
                projectId={project.id}
                teamUserIds={teamUserIds}
                occupiedUserIds={occupiedUserIds}
                onAccept={handleAccept}
                onReject={handleReject}
                onInvite={handleInvite}
                onCancelInvite={handleCancelInvite}
              />
            ))}
          </div>
        )}
      </div>
      <div className={styles.bigBlock}>
        <div className={styles.mainInfo}>
          <h3>Команда проекта</h3>
          <p>Утверждённый состав участников, реализующих проект</p>
        </div>
        <div className={styles.competencyList}>
          {isLoading ? (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }} aria-busy="true">
              <UserRowSkeleton />
              <UserRowSkeleton />
            </div>
          ) : occupiedRoleItems.length > 0 || unassignedTeamMembers.length > 0 ? (
            <>
              {occupiedRoleItems.map((item, index) => {
                const role = item.role
                const memberSkills = role.skills.map((s) => ({
                  id: s.skillId,
                  name: s.skillName,
                }))
                return (
                  <TeamMemberCard
                    key={`${role.roleId}-${item.user.userId}`}
                    user={item.user}
                    skills={memberSkills}
                    role={role.meta.name}
                    index={index}
                    name={role.meta.name}
                    isRequired={role.minPlacesCount > 0}
                    occurrenceIndex={role.occurrenceIndex}
                    totalOccurrences={role.totalOccurrences}
                    onRemove={() => handleRemoveMember(item.user)}
                    onScore={() => handleScoreMember(item.user)}
                  />
                )
              })}
              {unassignedTeamMembers.map((user, idx) => {
                const matchedRole = project.roles?.find((r) =>
                  r.placeUserIds?.includes(user.userId) ||
                  (user.roles && user.roles.some((ur) => ur.toLowerCase() === r.meta?.name?.toLowerCase()))
                )?.meta?.name
                const userRole = matchedRole || user.roles?.find((r) => !isPseudoRole(r)) || ''

                return (
                  <TeamMemberCard
                    key={user.userId}
                    user={user}
                    skills={[]}
                    role={userRole || undefined}
                    index={occupiedRoleItems.length + idx}
                    name={userRole || undefined}
                    onRemove={() => handleRemoveMember(user)}
                    onScore={() => handleScoreMember(user)}
                  />
                )
              })}
            </>
          ) : (
            <div className={styles.emptyState}>
              <p>Команда пока формируется</p>
            </div>
          )}
        </div>

      </div>
    </div>
  )
}

