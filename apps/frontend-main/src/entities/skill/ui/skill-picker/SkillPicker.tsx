import styles from './SkillPicker.module.css'
import type { Skill } from '../../model/types';

type SkillPickerProps = {
  skills: Skill[];
  onSelect: (skill: Skill) => void;
  onClose: () => void;
  isLoading?: boolean;
  isError?: boolean;
  onRetry?: () => void;
  totalForCompetency?: number;
};

export const SkillPicker = ({
  skills,
  onSelect,
  onClose,
  isLoading,
  isError,
  onRetry,
  totalForCompetency,
}: SkillPickerProps) => {
  return (
    <div className={styles.modalBody}>
      <div className={styles.skillsList}>
        {isLoading ? (
          <p className={styles.allSelected}>Загрузка навыков...</p>
        ) : isError ? (
          <div className={styles.errorState}>
            <p className={styles.allSelected}>Не удалось загрузить навыки</p>
            {onRetry && (
              <button type="button" className={styles.retryButton} onClick={onRetry}>
                Повторить
              </button>
            )}
          </div>
        ) : (
          <>
            {skills.map((skill) => (
              <button type="button" key={skill.id} className={styles.skill} onClick={() => onSelect(skill)}>
                {skill.name}
              </button>
            ))}

            {skills.length === 0 && (
              <p className={styles.allSelected}>
                {totalForCompetency === 0
                  ? 'Для этой компетенции нет доступных навыков'
                  : 'Все доступные навыки выбраны'}
              </p>
            )}
          </>
        )}
      </div>

      <button
        type="button"
        className={styles.closeButton}
        onClick={onClose}
      >
        свернуть
      </button>
    </div>
  );
};
