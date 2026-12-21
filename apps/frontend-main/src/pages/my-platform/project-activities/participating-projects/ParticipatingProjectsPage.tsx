import clsx from 'clsx'
import { useEffect, useState } from 'react'
import styles from './ParticipatingProjectsPage.module.css'
import { getFilteredProjects, type ArchiveGradeFilter } from './lib/filterParticipatingProjects'
import { StudentParticipatingProjectCard } from '@/widgets/student-project-card'
import { useMe } from '@/entities/user'
import { CompletedProjects, NoProjectsFallback, useParticipatingProjects } from '@/entities/project'
import {useNavigate} from "react-router-dom";
import { ProjectSkeleton } from "@/shared/ui/skeleton";
import { ROUTES } from "@/shared/config";
import NoActiveProject from '@/shared/assets/no_active_project.svg?react'

export function ParticipatingProjectsPage() {
  const { data, isLoading } = useParticipatingProjects({ limit: 100 })
  const navigate = useNavigate()
  const projects = data?.projects || []

  const { data: me, isLoading: isMeLoading } = useMe()
  const myGrade = me?.grade ?? 1

  const [selectedArchiveGrade, setSelectedArchiveGrade] = useState<ArchiveGradeFilter>(myGrade)
  useEffect(() => setSelectedArchiveGrade(myGrade), [myGrade])

  const { activeProjects, archivedProjects, hasUndatedArchived } = me
    ? getFilteredProjects(projects, me, selectedArchiveGrade, myGrade)
    : { activeProjects: [], archivedProjects: [], hasUndatedArchived: false }

  const hasActiveProjects = activeProjects.length > 0
  const hasArchivedProjects = archivedProjects.length > 0

  return (
    <div className={styles.container}>
      <div className={styles.activeBlock}>
        <h3 className={styles.title}>Активные проекты</h3>
        <div className={styles.list}>
          {isLoading || isMeLoading ? (
            <>
              <ProjectSkeleton />
              <ProjectSkeleton />
            </>
          ) : hasActiveProjects ? (
            activeProjects.map(({ project, competencyId }) => (
              <StudentParticipatingProjectCard key={project.id} project={project} competencyId={competencyId} />
            ))
          ) : (
            <NoProjectsFallback
              title='Активного проекта пока нет'
              description='Переходите в каталог проектов, выбирайте интересующие и успевайте подать заявки до конца набора!'
              buttonType={"green"}
              image={<NoActiveProject/>}
              buttonText={'Выбрать проект'}
              onClick={() => {
                navigate(ROUTES.PROJECTS.BASE)
              }}
            />
          )}
        </div>
      </div>
      <CompletedProjects
        title="История проектов"
        switchComponent={
          <div className={styles.buttonList}>
            {Array.from({ length: myGrade }, (_, i) => (
              <button
                className={clsx(styles.gradeButton, i + 1 === selectedArchiveGrade && styles.active)}
                onClick={() => setSelectedArchiveGrade(i + 1)}
                type='button'
                key={i + 1}
              >
                {i + 1} курс
              </button>
            ))}
            {hasUndatedArchived && (
              <button
                className={clsx(styles.gradeButton, selectedArchiveGrade === 'other' && styles.active)}
                onClick={() => setSelectedArchiveGrade('other')}
                type='button'
              >
                Без привязки к курсу
              </button>
            )}
          </div>
        }
        isEmpty={!(isLoading || isMeLoading) && !hasArchivedProjects}
        emptyTitle={
          selectedArchiveGrade === 'other'
            ? 'Нет проектов без привязки к курсу'
            : `На ${selectedArchiveGrade} курсе вы не участвовали в проектах`
        }
        emptySubtitle="Выбирайте подходящие проекты из каталога. Все проекты, в которых вы участвовали, будут храниться здесь вместе со статистикой."
      >
        {isLoading || isMeLoading ? (
          <ProjectSkeleton />
        ) : (
          archivedProjects.map(({ project, competencyId }) => (
            <StudentParticipatingProjectCard key={project.id} project={project} competencyId={competencyId} />
          ))
        )}
      </CompletedProjects>
    </div>
  )
}
