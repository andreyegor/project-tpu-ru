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
  label?: string
  note?: string
}

export function EditCheckpointGroupButton({ group, label, note }: EditCheckpointGroupButtonProps) {
  const [isModalOpen, setIsModalOpened] = useState(false)
  const { mutate: editGroup, isPending } = useEditCheckpointGroup()

  const [fields, setFields] = useState<Field[]>([...group.checkpoints.map(mapCheckpointToField), createEmptyField()])

  const handleOpen = () => {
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
    setFields(f => {
      const next = f.filter((_, i) => i !== index)
      return next.length === 0 ? [createEmptyField()] : next
    })
  }

  const nonEmptyFields = fields.filter(f => f.name.trim() !== '' || f.date !== null)

  const handleSubmit = (e: SyntheticEvent<HTMLFormElement, SubmitEvent>) => {
    e.preventDefault()
    editGroup(
      {
        id: group.id,
        title: group.title ?? '',
        checkpoints: nonEmptyFields
          .filter(f => f.name.trim() && f.date)
          .map(f => ({ title: f.name.trim(), deadline: f.date! }))
      },
      { onSuccess: () => setIsModalOpened(false) }
    )
  }

  const isIdentical =
    nonEmptyFields.length === group.checkpoints.length &&
    nonEmptyFields.every((f, i) => {
      const g = group.checkpoints[i]
      return g !== undefined && f.name.trim() === g.title && f.date?.getTime() === g.deadline.getTime()
    })

  const isReady =
    nonEmptyFields.length > 0 &&
    nonEmptyFields.every(f => f.name.trim() !== '' && f.date !== null) &&
    !isIdentical

  return (
    <>
      {label ? (
        <button
          type='button'
          className={styles.textButton}
          onClick={handleOpen}
        >
          <EditIcon className={styles.icon} aria-hidden />
          <span>{label}</span>
        </button>
      ) : (
        <button
          type='button'
          aria-label={`Редактировать календарь «${group.title || group.id}»`}
          className={styles.button}
          onClick={handleOpen}
        >
          <EditIcon className={styles.icon} aria-hidden />
        </button>
      )}
      <Modal isOpened={isModalOpen} onClose={() => setIsModalOpened(false)}>
        <form onSubmit={handleSubmit}>
          <Card title={`Редактирование набора (${group.id})`} className={styles.form}>
            {note ? <p className={styles.note}>{note}</p> : null}
            <div className={styles.fields}>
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
