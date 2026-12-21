import clsx from 'clsx'
import type { KeyboardEventHandler, MouseEventHandler, ReactElement } from 'react'
import styles from './ProjectCardVertical.module.css'
import type { ProjectCardData } from '../../model/types'
import { ProjectCardHeader } from '../project-card-header/ProjectCardHeader'
import { typeProjectsLabel } from '../project-format-badge/typeProjectsLabel';

interface ProjectCardVerticalProps {
  project: ProjectCardData
  small?: boolean
  headerSlot?: ReactElement
  bodySlot?: ReactElement
  footerSlot?: ReactElement
  className?: string
  onClick?: MouseEventHandler<HTMLDivElement>
}

export function ProjectCardVertical({ project, small, headerSlot, bodySlot, footerSlot, className, onClick }: ProjectCardVerticalProps) {
  const { primaryTag, type, id, meta, isPromoted } = project
  const { title } = meta

  const handleKeyDown: KeyboardEventHandler<HTMLDivElement> = (e) => {
    if (!onClick || e.target !== e.currentTarget) return
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault()
      onClick(e as unknown as React.MouseEvent<HTMLDivElement>)
    }
  }

  return (
    <div
      className={clsx(styles.card, onClick && styles.clickable, className)}
      onClick={onClick}
      onKeyDown={onClick ? handleKeyDown : undefined}
      role={onClick ? 'button' : undefined}
      tabIndex={onClick ? 0 : undefined}
    >
      <ProjectCardHeader className={styles.header} label={primaryTag.name}>
        {headerSlot}
      </ProjectCardHeader>
      <div className={clsx(styles.content, small && styles.small)}>
        <div className={styles.main}>
          {!small && (
            <div className={styles.short}>
              {typeProjectsLabel(type)}
              {isPromoted && (
                <span className={styles.promotedBadge}>
                  <span aria-hidden="true">★</span> Продвигаемый
                </span>
              )}
              <div className={styles.id}>
                <span className={styles.label}>ID</span>
                <span className={`${styles.value} ellipsis`}>{id}</span>
              </div>
            </div>
          )}
          <h3 className={styles.title} title={title}>{title}</h3>
          {bodySlot}
        </div>
        {footerSlot}
      </div>
    </div>
  )
}
