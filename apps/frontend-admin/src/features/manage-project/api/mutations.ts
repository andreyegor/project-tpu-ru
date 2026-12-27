import { useMutation, useQueryClient } from '@tanstack/react-query'
import {
  projectQueryKeys,
  removeProjectTeamMember,
  reviewProjectProposal,
  setProjectPromoted,
  unblockProject,
  updateProjectStatus,
  type ProjectStatus,
  type ReviewProposalRequest
} from '@/entities/project'
import { useToastsStore } from '@/entities/toast'
import { getErrorMessage } from '@/shared'

export const useUpdateProjectStatus = (projectId: string) => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (payload: { status: ProjectStatus; comment?: string }) =>
      updateProjectStatus(projectId, payload.status, payload.comment),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.detail(projectId) })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.lists() })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.review(projectId) })
      show({ status: 'success', title: 'Успех', description: 'Статус проекта обновлён' })
    },
    onError: error => {
      const message = getErrorMessage(error)
      show({ status: 'error', title: 'Ошибка', description: `Не удалось обновить статус: ${message}` })
    }
  })
}

export const useSetProjectPromoted = (projectId: string) => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (isPromoted: boolean) => setProjectPromoted(projectId, isPromoted),
    onSuccess: (_, isPromoted) => {
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.detail(projectId) })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.lists() })
      show({
        status: 'success',
        title: 'Успех',
        description: isPromoted ? 'Проект продвинут' : 'Продвижение снято'
      })
    },
    onError: error => {
      const message = getErrorMessage(error)
      show({ status: 'error', title: 'Ошибка', description: `Не удалось изменить promo: ${message}` })
    }
  })
}

export const useRemoveProjectTeamMember = (projectId: string) => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (userId: string) => removeProjectTeamMember(projectId, userId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.team(projectId) })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.detail(projectId) })
      show({ status: 'success', title: 'Успех', description: 'Участник удалён из команды' })
    },
    onError: error => {
      const message = getErrorMessage(error)
      show({ status: 'error', title: 'Ошибка', description: `Не удалось удалить участника: ${message}` })
    }
  })
}

export const useUnblockProject = (projectId: string) => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: () => unblockProject(projectId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.detail(projectId) })
      show({ status: 'success', title: 'Успех', description: 'Timesheet разблокирован' })
    },
    onError: error => {
      const message = getErrorMessage(error)
      show({ status: 'error', title: 'Ошибка', description: `Не удалось разблокировать: ${message}` })
    }
  })
}

export const useReviewProposal = () => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (payload: {
      proposalId: string
      projectId: string
      body: ReviewProposalRequest
    }) => reviewProjectProposal(payload.proposalId, payload.body),
    onSuccess: (_, variables) => {
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.proposalsAll() })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.proposal(variables.projectId) })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.detail(variables.projectId) })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.lists() })
      show({
        status: 'success',
        title: 'Успех',
        description:
          variables.body.verdict === 'Approved'
            ? 'Правки проекта одобрены и применены'
            : 'Правки проекта отклонены'
      })
    },
    onError: error => {
      const message = getErrorMessage(error)
      show({ status: 'error', title: 'Ошибка', description: `Не удалось сохранить решение: ${message}` })
    }
  })
}
