import clsx from 'clsx';
import styles from './Portfolio.module.css'
import BackIcon from '@/shared/ui/icons/back.svg?react';
import {useEffect, useState} from "react";
import {useUpdateProfileMeta} from "@/entities/user";
import {normalizeExternalUrl} from "@/shared/lib";
import PortfolioSrc from '@/shared/assets/3d/Portfolio.webp'

type PortfolioProps = {
  firstValue: string;
  readonly?: boolean;
}

export function Portfolio({ readonly, firstValue }: PortfolioProps) {
  const [value, setValue] = useState<string>(firstValue);
  const [savedValue, setSavedValue] = useState<string>(firstValue);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const { mutate: updateProfileMeta, isPending } = useUpdateProfileMeta();

  useEffect(() => {
    setValue(firstValue);
    setSavedValue(firstValue);
  }, [firstValue]);

  const isEdit = value !== savedValue;

  const handleDelete = () => {
    setErrorMessage(null);
    updateProfileMeta(
      { portfolioLink: null },
      {
        onSuccess: () => {
          setValue('');
          setSavedValue('');
          setErrorMessage(null);
        },
        onError: () => {
          setErrorMessage('Не удалось удалить ссылку. Прежняя ссылка сохранена.');
        },
      }
    );
  };

  const handleSubmit = () => {
    if (!value.trim() && savedValue) {
      handleDelete();
      return;
    }

    const normalized = normalizeExternalUrl(value);

    if (!normalized) {
      setErrorMessage('Прикрепите действующую ссылку');
      return;
    }

    setErrorMessage(null);
    updateProfileMeta(
      { portfolioLink: normalized },
      {
        onSuccess: () => {
          setValue(normalized);
          setSavedValue(normalized);
          setErrorMessage(null);
        },
        onError: () => {
          setErrorMessage('Не удалось сохранить изменения. Попробуйте ещё раз.');
        },
      }
    );
  }

  const handleCancel = () => {
    setValue(savedValue);
    setErrorMessage(null);
  }

  return (
    <div className={styles.container}>
      <h3>Портфолио</h3>
      <div className={styles.body}>
        {!readonly && (
          <p>
            Формат работы на платформе не требует обязательного портфолио, но в борьбе за топовые, реальные и оплачиваемые
            проекты важна каждая деталь. Дополнительное портфолио станет весомым плюсом при рассмотрении вашей кандидатуры
            менеджером проекта и выделит вас на фоне других студентов.
          </p>
        )}
        <div className={styles.validContainer}>
          <div className={clsx(styles.inputWrapper, errorMessage && styles.errorState)}>
            <input
              name="portfolioLink"
              id="portfolioLink"
              type="url"
              aria-label="Ссылка на портфолио"
              value={value}
              onChange={(e) => {
                setValue(e.target.value);
                if (errorMessage) setErrorMessage(null)
              }}
              disabled={readonly || isPending}
              className={styles.input}
              placeholder={readonly ? "Портфолио отсутствует" : "Вставьте ссылку на портфолио"}
            />
            {!readonly ? (
              <div className={styles.buttonContainer}>
                {savedValue && !isEdit && (
                  <button type="button" className={styles.deleteButton} onClick={handleDelete} disabled={isPending}>
                    Удалить ссылку
                  </button>
                )}
                {isEdit && (
                  <button type="button" className={styles.cancelButton} onClick={handleCancel} disabled={isPending}>
                    Отмена
                  </button>
                )}

                <button type="button" className={styles.saveButton} onClick={handleSubmit} disabled={!isEdit || isPending}>
                  {isPending ? 'Сохранение...' : 'Сохранить'}
                </button>
              </div>
            ) : (
              <button
                type="button"
                className={styles.saveButton}
                disabled={!value}
                onClick={ () => {
                  const normalized = normalizeExternalUrl(value);
                  if (normalized) {
                    window.open(normalized, '_blank', 'noopener, noreferrer');
                  }
                }
                }
              >
                  Посмотреть
                <BackIcon className={styles.backIcon} />
              </button>
            )}
          </div>

          {errorMessage && (
            <p className={styles.errorText} role="alert">
              {errorMessage}
            </p>
          )}
        </div>
        {readonly && <img className={styles.image} src={PortfolioSrc} alt={"Картинка портфолио"} loading="lazy" decoding="async" />}
      </div>
    </div>
  )
}