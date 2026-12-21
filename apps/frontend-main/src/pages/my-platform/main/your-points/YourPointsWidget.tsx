import GoIcon from '@/shared/ui/icons/go.svg?react'
import TpuPoint from '@/shared/ui/icons/tpuPoint.svg?react'
import { InfoTooltip } from '@/shared/ui/info-tooltip'
import { TextSkeleton } from '@/shared/ui/skeleton'
import type { ClosingDiscipline } from './model/types'
import styles from './YourPointsWidget.module.css'
import ShopTooltipeSrc from '@/shared/assets/3d/Shop_Tooltipe.webp'

type YourPointsWidgetProps = {
  disciplines?: ClosingDiscipline[]
  isDisciplinesLoading?: boolean
  tpuPoints?: number
  isPointsLoading?: boolean
}

export const YourPointsWidget = ({ disciplines, isDisciplinesLoading, tpuPoints, isPointsLoading }: YourPointsWidgetProps) => {
  return (
    <div className={styles.mainContainer}>
      <p className={styles.mainTitle}>Ваши баллы</p>
      <p className={`hidden-mobile ${styles.description}`}>{'Здесь показан прогресс вашего завершения и баллы магазина'}</p>

      <div className={styles.content}>
        <div className={styles.container}>
          <p className={styles.title}>Закрытие дисциплин</p>
          <ul className={styles.disciplinesList}>
            {isDisciplinesLoading ? (
              <li className={styles.disciplineItem} aria-busy="true">
                <TextSkeleton rows={1} style={{ width: 60, height: 16 }} />
                <div className={styles.progressContainer}>
                  <div className={styles.progressBar}>
                    <span className={styles.progressFill} style={{ width: '0%' }} />
                  </div>
                  <TextSkeleton rows={1} style={{ width: 45, height: 14 }} />
                </div>
              </li>
            ) : disciplines && disciplines.length > 0 ? (
              disciplines.map(discipline => (
                <li key={discipline.title} className={styles.disciplineItem}>
                  <span className={styles.disciplineName}>{discipline.title}</span>
                  <div className={styles.progressContainer}>
                    <div className={styles.progressBar}>
                      <span
                        className={styles.progressFill}
                        style={{
                          width: `${Math.min(100, Math.max(0, (discipline.currentProgress / (discipline.maxProgress || 100)) * 100))}%`
                        }}
                      />
                    </div>
                    <span className={styles.progressText}>
                      {`${discipline.currentProgress}/${discipline.maxProgress} `}
                      <span className={styles.pointsText}>бал.</span>
                    </span>
                  </div>
                </li>
              ))
            ) : (
              <li className={styles.emptyText}>Нет активных проектов</li>
            )}
          </ul>
          <InfoTooltip
            title='Обменивай баллы на мерч!'
            body={[
              {
                text: ['После закрытия дисциплин оставшиеся баллы конвертируются в валюту магазина, которую можно тратить на мерч и цифровые товары. Копи больше валюты и забирай топ вещи ТПУ!']
              }
            ]}
            size={'large'}
            image={ShopTooltipeSrc}
            pointer={'topRight'}
            importantText={'Магазин будет доступен в летнем обновлении'}
            link={'sdfsdsdsds'}
            className={styles.infoTooltip}
            iconClassName={styles.infoIconTooltip}
            type={'help'}
          />
        </div>

        <div className={styles.shop}>
          <div className={styles.shopTitle}>
            <p>
              Магазин <span className='hidden-mobile'>ТПУ</span>
            </p>
            <div className={styles.goIcon}>
              <GoIcon />
            </div>
          </div>
          <div className={styles.pointContainer}>
            {isPointsLoading || tpuPoints === undefined ? (
              <TextSkeleton rows={1} style={{ width: 28, height: 18 }} />
            ) : (
              tpuPoints
            )}
            <TpuPoint />
          </div>
        </div>
      </div>
    </div>
  )
}
