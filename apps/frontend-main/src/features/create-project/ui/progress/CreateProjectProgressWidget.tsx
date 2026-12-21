import styles from './CreateProjectProgressWidget.module.css'
import type { CreateProjectForm } from '../../model/useProjectWizard';
import { StepProgressBadge } from '@/shared/ui/step-progress-badge';
import clsx from "clsx";
import {useStore} from "@tanstack/react-form";
import { calculateProjectDraftProgress } from '@/entities/project';

interface CreateProjectProgressWidgetProps {
  form: CreateProjectForm;
  onStepClick?: (index: number) => void;
}

export const CreateProjectProgressWidget = ({form, onStepClick}: CreateProjectProgressWidgetProps) => {
  const formValues = useStore(form.store, (state) => state.values)

  const { steps } = calculateProjectDraftProgress(formValues)
  const step1Progress = steps[1]
  const step2Progress = steps[2]
  const step3Progress = steps[3]
  const step4Progress = steps[4]
  const step5Progress = steps[5]

  const progresses = [step1Progress, step2Progress, step3Progress, step4Progress, step5Progress];
  const currentStepIndex = progresses.findIndex(p => p < 100);
  const isDataFillActive = currentStepIndex >= 2 || currentStepIndex === -1;

  const getSubtitleClass = (index: number) => {
    if (progresses[index] === 100) return styles.subtitlePassed;
    if (index === currentStepIndex) return styles.subtitleCurrent;
    return styles.subtitleInactive;
  };

  return (
    <aside className={styles.progressBlock}>

      <div className={styles.block}>
        <p className={styles.title}>
          Создание проекта
        </p>
        <div className={styles.progressRow} onClick={() => onStepClick?.(0)}>
          <StepProgressBadge
            progress={step1Progress}
            step={1}
          />
          <p className={clsx(styles.subtitle, getSubtitleClass(0))}>
            Выбор типа
          </p>
        </div>

        <div className={styles.progressRow} onClick={() => onStepClick?.(1)}>
          <StepProgressBadge
            progress={step2Progress}
            step={2}
          />
          <p className={clsx(styles.subtitle, getSubtitleClass(1))}>
            Основная информация
          </p>
        </div>
      </div>

      <div className={styles.block}>
        <p className={clsx(styles.title, !isDataFillActive && styles.titleInactive)}>
          Заполнение данных
        </p>
        <div className={styles.progressRow} onClick={() => onStepClick?.(2)}>
          <StepProgressBadge
            progress={step3Progress}
            step={3}
          />
          <p className={clsx(styles.subtitle, getSubtitleClass(2))}>
            Требования к продукту
          </p>
        </div>

        <div className={styles.progressRow} onClick={() => onStepClick?.(3)}>
          <StepProgressBadge
            progress={step4Progress}
            step={4}
          />
          <p className={clsx(styles.subtitle, getSubtitleClass(3))}>
            Компетенции
          </p>
        </div>

        <div className={styles.progressRow} onClick={() => onStepClick?.(4)}>
          <StepProgressBadge
            progress={step5Progress}
            step={5}
          />
          <p className={clsx(styles.subtitle, getSubtitleClass(4))}>
            Даты и ресурсы
          </p>
        </div>
      </div>

    </aside>
  )
}
