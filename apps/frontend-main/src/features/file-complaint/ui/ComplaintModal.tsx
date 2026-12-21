import { useState } from 'react'
import styles from './ComplaintModal.module.css'
import TpuLogoDark from '@/shared/assets/tpu_logo.svg?react'
import GreenLike from '@/shared/ui/icons/green_round_like.svg?react'
import { Modal } from '@/shared/ui/modals/modal'
import { FilledButton } from '@/shared/ui/elements/buttons'
import { BigTextField } from '@/shared/ui/fields/text-field'
import { Faq, type FaqItem } from '@/shared/ui/faq'
import { useFileComplaint } from '@/entities/complaint'
import { useMe } from '@/entities/user'

const COMPLAINT_FAQ_ITEMS: FaqItem[] = [
  {
    id: 'when-to-write',
    question: 'Когда стоит писать в поддержку?',
    answer:
      'Если на платформе произошла ошибка, данные отображаются неверно, вы не можете выполнить нужное действие или столкнулись с нарушением правил.',
  },
  {
    id: 'what-to-describe',
    question: 'Что указать в описании проблемы?',
    answer:
      'Кратко опишите, что произошло, на какой странице, какие шаги вы уже пробовали и что ожидали увидеть. Чем конкретнее описание, тем быстрее мы сможем помочь.',
  },
  {
    id: 'response-time',
    question: 'Как быстро ответят на обращение?',
    answer:
      'Обычно обращения рассматриваются в рабочие дни. Если понадобится уточнение, мы свяжемся с вами по контактам из профиля.',
  },
  {
    id: 'privacy',
    question: 'Кто увидит моё обращение?',
    answer:
      'Обращение доступно только команде модерации и поддержки. Другие пользователи платформы его не видят.',
  },
]

export interface ComplaintModalProps {
  isOpen: boolean
  onClose: () => void
  targetUserId?: number
}

export const ComplaintModal = ({
  isOpen,
  onClose,
  targetUserId,
}: ComplaintModalProps) => {
  const [reason, setReason] = useState('')
  const [isSubmitted, setIsSubmitted] = useState(false)

  const { data: me } = useMe()
  const { mutate: sendComplaint, isPending, error } = useFileComplaint()

  const handleClose = () => {
    setReason('')
    setIsSubmitted(false)
    onClose()
  }

  const handleSubmit = () => {
    const trimmed = reason.trim()
    if (!trimmed || isPending) return

    const currentUserId = targetUserId ?? (me?.id ? Number(me.id) : 0)

    sendComplaint(
      {
        targetUserId: currentUserId,
        reason: trimmed,
      },
      {
        onSuccess: () => {
          setIsSubmitted(true)
        },
      }
    )
  }

  return (
    <Modal isOpen={isOpen} onClose={handleClose} variant={isSubmitted ? 'default' : "grey100"}>
        {isSubmitted ? (
          <div className={styles.successContainer}>
            <GreenLike/>
            <div>
              <h3 className={styles.successTitle}>Обращение отправлено!</h3>
              <p className={styles.successDesc}>
                Спасибо за обратную связь. Мы изучим вашу проблему и свяжемся с вами при необходимости.
              </p>
            </div>

            <FilledButton textButton="Понятно" onClick={handleClose} />
          </div>
        ) : (
          <>
            <Modal.Header title={'Столкнулись с проблемой?'}/>

            <div className={styles.body}>
              <Faq
                items={COMPLAINT_FAQ_ITEMS}
                className={styles.faq}
                itemClassName={styles.faqItem}
              />

              <BigTextField
                className={styles.textArea}
                value={reason}
                placeholder="Опишите свою проблему"
                maxLength={1500}
                onChange={(e) => setReason(e.target.value)}
              />
              {error && (
                <p className={styles.errorText}>
                  Не удалось отправить обращение. Пожалуйста, попробуйте позже.
                </p>
              )}
              <div className={styles.submitRow}>
                <FilledButton
                  textButton={isPending ? 'Отправка...' : 'Отправить'}
                  onClick={handleSubmit}
                  disabled={!reason.trim() || isPending}
                  className={styles.submitButton}
                />
              </div>
            </div>

            <Modal.Footer>
              <div className={styles.footer}>
                <div className={styles.contacts}>
                  <span className={styles.contactsLabel}>Контакты тех. поддержки</span>
                  <a href="mailto:support@tpu.ru" className={styles.contactsEmail}>
                    support@tpu.ru
                  </a>
                </div>

                <div className={styles.actions}>
                  <TpuLogoDark/>

                </div>
              </div>
            </Modal.Footer>
          </>
        )}
    </Modal>
  )
}
