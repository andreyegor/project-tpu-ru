import { useMemo } from 'react'
import { useNavigate } from 'react-router-dom'
import clsx from 'clsx'
import styles from './DraftProjectCard.module.css'
import {
  ProjectCardHorizontal,
  mapDraftToProjectCardData,
  getDraftProgress,
  type ProjectDraft,
} from '@/entities/project'
import { TagBadgeList } from '@/entities/tag'
import { OutlineButton } from '@/shared/ui/elements/buttons'
import { ROUTES } from '@/shared/config'
import { StepProgressBadge } from '@/shared/ui/step-progress-badge'
import {PartnerRow, PartnerRowSkeleton, usePartnerById} from '@/entities/partner'

export interface DraftProjectCardProps {
  draft: ProjectDraft
  className?: string
  onContinue?: () => void
}

export const DraftProjectCard = ({ draft, className, onContinue }: DraftProjectCardProps) => {
  const navigate = useNavigate()

  const draftProject = useMemo(() => {
    return mapDraftToProjectCardData(draft)
  }, [draft])

  const progress = useMemo(() => {
    return getDraftProgress(draft)
  }, [draft])

  const partnerId = draftProject?.partner?.userPartnerId == null ? draftProject?.partner?.id || '' : ''
  const { data: fetchedPartner, isLoading: isPartnerLoading } = usePartnerById(partnerId, Boolean(partnerId))
  const partner = fetchedPartner || (draftProject?.partner?.name ? draftProject.partner : undefined)

  const handleContinue = () => {
    if (onContinue) {
      onContinue()
    } else {
      navigate(`${ROUTES.PROJECTS.CREATE}?draft=true`)
    }
  }

  if (!draftProject) return null

  return (
    <ProjectCardHorizontal
      className={clsx(styles.card, className)}
      project={draftProject}
      mainSlot={
        isPartnerLoading && partnerId && !partner ? (
          <PartnerRowSkeleton />
        ) : partner && partner.name ? (
          <PartnerRow partner={partner} />
        ) : undefined
      }
      headerSlot={
        draftProject.tags.length > 0 ? (
          <div className={styles.headerSlot}>
            <TagBadgeList tags={draftProject.tags} visibleCount={3} />
            <p>черновик</p>
          </div>
        ) : undefined
      }
      sideSlot={
        <div className={styles.progress}>
          <div className={styles.progressRow}>
            <StepProgressBadge step={3} progress={progress.steps[3]} />
            <p className={!progress.steps[3] ? styles.empty : ''}>
              Требования к продукту
            </p>
          </div>

          <div className={styles.progressRow}>
            <StepProgressBadge step={4} progress={progress.steps[4]} />
            <p className={!progress.steps[4] ? styles.empty : ''}>
              Компетенции
            </p>
          </div>

          <div className={styles.progressRow}>
            <StepProgressBadge step={5} progress={progress.steps[5]} />
            <p className={!progress.steps[5] ? styles.empty : ''}>
              Даты и ресурсы
            </p>
          </div>
        </div>
      }
      footerSlot={
        <div className={styles.footerDraft}>
          <p>Заполнен на {progress.total}%</p>
          <OutlineButton
            textButton={'Продолжить заполнять'}
            onClick={handleContinue}
          />
        </div>
      }
    />
  )
}
