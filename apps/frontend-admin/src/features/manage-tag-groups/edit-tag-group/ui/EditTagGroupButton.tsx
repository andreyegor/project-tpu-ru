import { useState } from 'react'
import styles from './EditTagGroupButton.module.css'
import { useEditTagGroup } from '../api/mutations'
import type { TagGroup } from '@/entities/tag'
import { AgreeButton, Card, EditIcon, Input, Modal } from '@/shared'

interface EditTagGroupButtonProps {
  group: Omit<TagGroup, 'tags'>
}

export function EditTagGroupButton({ group }: EditTagGroupButtonProps) {
  const [isModalOpen, setIsModalOpened] = useState(false)
  const [value, setValue] = useState(group.name)

  const { mutate: editGroup, isPending } = useEditTagGroup()

  const handleOpen = () => {
    setValue(group.name)
    setIsModalOpened(true)
  }

  const handleSubmit = (e: React.SyntheticEvent<HTMLFormElement, SubmitEvent>) => {
    e.preventDefault()
    editGroup({ id: group.id, name: value }, { onSettled: () => setIsModalOpened(false) })
  }

  return (
    <>
      <button
        type='button'
        aria-label={`Редактировать группу тегов «${group.name}»`}
        className={styles.button}
        style={{ background: 'none', border: 'none', padding: 0, display: 'inline-flex', cursor: 'pointer' }}
        onClick={handleOpen}
      >
        <EditIcon aria-hidden />
      </button>
      <Modal isOpened={isModalOpen} onClose={() => setIsModalOpened(false)}>
        <Card title='Изменение группы тегов'>
          <form className={styles.form} onSubmit={handleSubmit}>
            <Input placeholder='Имя группы' value={value} onChange={e => setValue(e.target.value)} onClear={() => setValue('')} />
            <AgreeButton isLoading={isPending} disabled={!value.trim() || value === group.name}>
              Подтвердить
            </AgreeButton>
          </form>
        </Card>
      </Modal>
    </>
  )
}
