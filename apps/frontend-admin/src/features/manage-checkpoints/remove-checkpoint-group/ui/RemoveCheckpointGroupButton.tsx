import { useState } from 'react'
import { useRemoveCheckpointGroup } from '../api/mutations'
import type { CheckpointGroup } from '@/entities/checkpoint'
import { CloseButton, ConfirmModal } from '@/shared'

interface RemoveCheckpointGroupButtonProps {
  group: CheckpointGroup
}

const formatGroupLabel = (group: CheckpointGroup): string => {
  const title = group.title?.trim()
  const sorted = [...group.checkpoints].sort((a, b) => a.deadline.getTime() - b.deadline.getTime())
  const range =
    sorted.length > 0
      ? `${sorted[0].deadline.toLocaleDateString('ru-RU')} — ${sorted[sorted.length - 1].deadline.toLocaleDateString('ru-RU')}`
      : null
  const parts = [title || `ID ${group.id}`]
  if (range) parts.push(range)
  if (title) parts.push(`ID: ${group.id}`)
  return parts.join(', ')
}

export function RemoveCheckpointGroupButton({ group }: RemoveCheckpointGroupButtonProps) {
  const [isModalOpen, setIsModalOpen] = useState(false)
  const { mutate: removeGroup, isPending } = useRemoveCheckpointGroup()
  const label = formatGroupLabel(group)

  return (
    <>
      <CloseButton
        aria-label={`Удалить календарь «${group.title || group.id}»`}
        onClick={() => setIsModalOpen(true)}
      />
      <ConfirmModal
        isOpened={isModalOpen}
        isPending={isPending}
        text={`Удалить набор контрольных точек (${label})?`}
        onSubmit={() => removeGroup(group.id, { onSuccess: () => setIsModalOpen(false) })}
        onReject={() => setIsModalOpen(false)}
      />
    </>
  )
}
