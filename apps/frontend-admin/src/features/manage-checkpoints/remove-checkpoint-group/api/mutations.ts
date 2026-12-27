import { useMutation, useQueryClient } from '@tanstack/react-query'
import { checkpointQueryKeys, removeCheckpointGroup } from '@/entities/checkpoint'
import { useToastsStore } from '@/entities/toast'
import { getErrorMessage } from '@/shared'

export const useRemoveCheckpointGroup = () => {
  const queryClient = useQueryClient()
  const { show } = useToastsStore()

  return useMutation({
    mutationFn: (groupId: string) => removeCheckpointGroup(groupId),
    onSuccess: (_, groupId) => {
      void queryClient.invalidateQueries({ queryKey: checkpointQueryKeys.all })
      show({
        status: 'success',
        title: 'Успех',
        description: `Набор контрольных точек с ID ${groupId} удалён`
      })
    },
    onError: (error, id) => {
      const message = getErrorMessage(error)
      show({
        status: 'error',
        title: 'Ошибка',
        description: `Не удалось удалить набор контрольных точек (ID ${id}): ${message}. Календарь не изменён.`
      })
    }
  })
}
