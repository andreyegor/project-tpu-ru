import { useMemo } from 'react';
import clsx from 'clsx';
import styles from './MiniProjectCard.module.css';
import { ProjectCardHeader, type ProjectCardData, ProjectCardTeam, useProjects, useProjectTeam } from '@/entities/project';
import { countActionableApplications, useApplications } from "@/entities/application";

export type MiniProjectCardType = 'applications' | 'rating' | 'moderation'

export interface MiniProjectCardProps {
  project: ProjectCardData
  type?: MiniProjectCardType
  headerSlot?: React.ReactNode
  className?: string
}

export const MiniProjectCard = ({project, type, headerSlot, className}: MiniProjectCardProps) => {
  const isApplications = type === 'applications';
  const isModeration = type === 'moderation';

  const { data: applications } = useApplications({
    mode: 'AsOwner',
    projectId: project.id,
    offset: 0,
    limit: 100,
  }, isApplications)

  const { data: allProjectsData } = useProjects({ limit: 100 }, isApplications)
  const { data: team } = useProjectTeam(project.id)

  const actionableApplicationsCount = useMemo(
    () => countActionableApplications({
      roles: project.roles,
      teamUserIds: team?.map(member => member.userId),
      applications: applications?.applications,
      projects: allProjectsData?.projects,
    }),
    [project.roles, team, applications?.applications, allProjectsData?.projects]
  )

  return (
    <div className={clsx(styles.container, className)}>
      {headerSlot && (
        <div className={styles.headerSlot}>
          {headerSlot}
        </div>
      )}
      <ProjectCardHeader className={styles.header} label={project.primaryTag.name} />
      <div className={styles.body}>
        <p title={project.meta.title}>
          {project.meta.title}
        </p>
        <div className={styles.footer}>
          <div className={styles.labels}>
            {applications && type === 'applications' && (
              <p className={styles.totalApplications}>
                Всего откликов: {actionableApplicationsCount}
              </p>
            )}
          </div>

          {
            !isModeration && <ProjectCardTeam
              members={team}
              max={4}
              project={project}
            />
          }

        </div>
      </div>

    </div>
  )
}
