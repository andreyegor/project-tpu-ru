import { useState, type SyntheticEvent } from 'react'
import styles from './EditCheckpointGroupButton.module.css'
import type { Field } from './types'
import { mapCheckpointToField } from '../lib/mappers'
import { useEditCheckpointGroup } from '../api/mutations'
import { type CheckpointGroup } from '@/entities/checkpoint'
import { AgreeButton, Card, DatePicker, EditIcon, Input, Modal } from '@/shared'

const createEmptyField = (): Field => ({ id: crypto.randomUUID(), name: '', date: null })

interface EditCheckpointGroupButtonProps {
  group: CheckpointGroup
}

export function EditCheckpointGroupButton({ group }: EditCheckpointGroupButtonProps) {
  const [isModalOpen, setIsModalOpened] = useState(false)
  const { mutate: editGroup, isPending } = useEditCheckpointGroup()

  const [title, setTitle] = useState(group.title)
  const [fields, setFields] = useState<Field[]>([...group.checkpoints.map(mapCheckpointToField), createEmptyField()])

  const handleOpen = () => {
    setTitle(group.title)
    setFields([...group.checkpoints.map(mapCheckpointToField), createEmptyField()])
    setIsModalOpened(true)
  }

  const handleChange = (index: number, fieldName: 'name' | 'date', value: string | (Date | null)) => {
    setFields(f => {
      const newFields: Field[] = f.map((item, i) => (i === index ? { ...item, [fieldName]: value } : item))

      const targetField = newFields[index]
      const isEmpty = targetField.name.trim() === '' && targetField.date === null

      if (index === f.length - 1 && !isEmpty) {
        newFields.push(createEmptyField())
      }

      return newFields
    })
  }

  const handleRemove = (index: number) => {
    setFields(f => f.filter((_, i) => i !== index))
  }

  const handleSubmit = (e: SyntheticEvent<HTMLFormElement, SubmitEvent>) => {
    e.preventDefault()
    editGroup(
      { id: group.id, title, checkpoints: fields.filter(f => f.name.trim() && f.date).map(f => ({ title: f.name, deadline: f.date! })) },
      { onSuccess: () => setIsModalOpened(false) }
    )
  }

  const nonEmptyFields = fields.slice(0, -1)

  const isIdentical =
    title === group.title &&
    nonEmptyFields.length === group.checkpoints.length &&
    nonEmptyFields.every((f, i) => {
      const g = group.checkpoints[i]
      return f.name === g.title && f.date?.getTime() === g.deadline.getTime()
    })

  const isReady = title !== '' && fields.length > 1 && nonEmptyFields.every(f => f.name && f.date) && !isIdentical

  return (
    <>
      <button
        type='button'
        aria-label={`Редактировать календарь «${group.title || group.id}»`}
        className={styles.button}
        style={{ background: 'none', border: 'none', padding: 0, display: 'inline-flex', cursor: 'pointer' }}
        onClick={handleOpen}
      >
        <EditIcon aria-hidden />
      </button>
      <Modal isOpened={isModalOpen} onClose={() => setIsModalOpened(false)}>
        <form onSubmit={handleSubmit}>
          <Card title='Редактирование набора' className={styles.form}>
            <div className={styles.fields}>
              <Input
                placeholder='Название набора'
                value={title}
                onChange={e => setTitle(e.target.value)}
              ></Input>
              {fields.map((f, i) => (
                <Input
                  key={f.id}
                  className={styles.field}
                  placeholder='Название чекпоинта'
                  value={f.name}
                  onChange={e => handleChange(i, 'name', e.target.value)}
                  onClear={() => handleRemove(i)}
                  isCloseAlwaysVisible={i !== fields.length - 1}
                >
                  <DatePicker value={f.date} onChange={date => handleChange(i, 'date', date)} position='left' />
                </Input>
              ))}
            </div>
            <AgreeButton className={styles.submitButton} isLoading={isPending} disabled={!isReady}>
              Применить
            </AgreeButton>
          </Card>
        </form>
      </Modal>
    </>
  )
}
