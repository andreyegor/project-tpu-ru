import { useMutation, useQueryClient } from '@tanstack/react-query'
import {
  checkpointQueryKeys,
  editCheckpointGroup,
  type CheckpointGroup
} from '@/entities/checkpoint'
import { projectQueryKeys } from '@/entities/project'
import { useToastsStore } from '@/entities/toast'
import { getErrorMessage } from '@/shared'

export const useEditCheckpointGroup = () => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (newGroup: CheckpointGroup) => editCheckpointGroup(newGroup),
    onSuccess: (_, newGroup) => {
      void queryClient.invalidateQueries({ queryKey: checkpointQueryKeys.all })
      void queryClient.invalidateQueries({ queryKey: projectQueryKeys.all })
      show({
        status: 'success',
        title: 'Успех',
        description: `Набор контрольных точек с ID ${newGroup.id} обновлён`
      })
    },
    onError: (error, { id }) => {
      const message = getErrorMessage(error)
      show({
        status: 'error',
        title: 'Ошибка',
        description: `Не удалось обновить набор контрольных точек (ID ${id}): ${message}. Календарь не изменён.`
      })
    }
  })
}
