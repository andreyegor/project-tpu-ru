import styles from './LinkModal.module.css'
import { useEffect, useState } from "react";
import { Modal } from "@/shared/ui/modals/modal";
import { DeleteButton, FilledButton, GreyButton } from "@/shared/ui/elements/buttons";

type LinkModalProps = {
  isOpen: boolean,
  onClose: () => void,
  onSubmit: (value: string) => void | Promise<void>,
  onDelete: () => void | Promise<void>,
  firstValue?: string
  typeLink: string
}

const formatSocialLink = (input: string): string => {
  if (!input) return '';
  if (input === '@') return '@';

  const cleaned = input.replace(/^@+/, '');
  if (!cleaned) return '';

  return `@${cleaned}`;
};

export function LinkModal({ isOpen, onClose, onSubmit, onDelete, firstValue = '', typeLink }: LinkModalProps) {
  const normalizedFirst = formatSocialLink(firstValue);
  const [value, setValue] = useState(() => normalizedFirst)
  const [isPending, setIsPending] = useState(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  useEffect(() => {
    setValue(formatSocialLink(firstValue || ''));
    setErrorMessage(null);
  }, [firstValue, isOpen]);

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const rawValue = e.target.value;

    if (rawValue.length > 33) return;

    const textWithoutAt = rawValue.replace(/^@+/, '');
    if (textWithoutAt && !/^[a-zA-Z0-9_.-]+$/.test(textWithoutAt)) {
      return;
    }

    const formatted = formatSocialLink(rawValue);
    setValue(formatted);
    if (errorMessage) setErrorMessage(null);
  };

  const handleFocus = () => {
    if (!value) {
      setValue('@');
    }
  };

  const handleBlur = () => {
    if (value === '@') {
      setValue('');
    }
  };

  const normalizedCurrent = value === '@' ? '' : value;

  const handleSubmit = async () => {
    if (isPending) return;
    setErrorMessage(null);
    setIsPending(true);
    try {
      await onSubmit(normalizedCurrent);
      onClose();
    } catch {
      setErrorMessage('Не удалось сохранить контакт. Попробуйте ещё раз.');
    } finally {
      setIsPending(false);
    }
  }

  const handleDelete = async () => {
    if (isPending) return;
    setErrorMessage(null);
    setIsPending(true);
    try {
      await onDelete();
      onClose();
    } catch {
      setErrorMessage('Не удалось удалить контакт. Попробуйте ещё раз.');
    } finally {
      setIsPending(false);
    }
  }

  return (
    <Modal isOpen={isOpen} onClose={onClose}>
      <Modal.SpecialBlock>
        <div className={styles.header}>
          <h3>
            {typeLink}
          </h3>
          {Boolean(firstValue) && (
            <DeleteButton
              onClick={() => void handleDelete()}
              textButton={'Удалить'}
            />
          )}

        </div>
      </Modal.SpecialBlock>

      <Modal.Body>
        <input
          className={styles.input}
          value={value}
          onChange={handleChange}
          onFocus={handleFocus}
          onBlur={handleBlur}
          disabled={isPending}
          placeholder={"@id"}
        />
        {errorMessage && (
          <p role="alert" style={{ color: 'var(--color-red, #e53e3e)', font: 'var(--inter-12-400)', marginTop: 8 }}>
            {errorMessage}
          </p>
        )}
      </Modal.Body>

      <Modal.Footer>
        <div className={styles.buttonContainer}>
          <GreyButton
            onClick={onClose}
            textButton={'Отмена'}
          />
          <FilledButton
            onClick={() => void handleSubmit()}
            disabled={normalizedCurrent === normalizedFirst || isPending}
            textButton={isPending ? 'Сохранение...' : 'Сохранить изменения'}
          />
        </div>
      </Modal.Footer>
    </Modal>
  )
}