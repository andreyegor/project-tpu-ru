import { useMutation, useQueryClient } from '@tanstack/react-query'
import {
  checkpointQueryKeys,
  createCheckpointGroup,
  type CheckpointGroup
} from '@/entities/checkpoint'
import { useToastsStore } from '@/entities/toast'
import { getErrorMessage } from '@/shared'

export const useCreateCheckpointGroup = () => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (group: Omit<CheckpointGroup, 'id'>) => createCheckpointGroup(group),
    onSuccess: (_, { title }) => {
      void queryClient.invalidateQueries({ queryKey: checkpointQueryKeys.all })
      show({
        status: 'success',
        title: 'Успех',
        description: `Группа контрольных точек «${title}» успешно создана`
      })
    },
    onError: (error, { title }) => {
      const message = getErrorMessage(error)
      show({
        status: 'error',
        title: 'Ошибка',
        description: `Не удалось создать группу контрольных точек «${title}»: ${message}`
      })
    }
  })
}
