import styles from './StudentWidget.module.css'
import { isActiveParticipatingProject, useParticipatingProjects } from "@/entities/project";
import {StudentParticipatingProjectCard} from "@/widgets/student-project-card";
import {ProjectsGrid} from "@/widgets/projects-grid";
import { GreyFilledButton } from "@/shared/ui/elements/buttons";
import { ProjectSkeleton } from "@/shared/ui/skeleton";
import { ROUTES } from "@/shared/config";
import {useNavigate} from "react-router-dom";
import { useMemo } from "react";

export const StudentWidget = () => {

  const { data: projects, isLoading } = useParticipatingProjects({ limit: 100 })
  const navigate = useNavigate()

  // NotImplemented (и прочие терминальные) не показываем и не считаем «активными».
  const allParticipating = useMemo(() => projects?.projects ?? [], [projects])
  const activeProjects = useMemo(
    () => allParticipating.filter(isActiveParticipatingProject),
    [allParticipating]
  )
  const participatingIds = useMemo(
    () => new Set(allParticipating.map(p => p.id)),
    [allParticipating]
  )

  return (
    <section className={styles.bodyContainer}>

      {
        isLoading ? (
          <div className={styles.bigBlock} aria-busy="true">
            <div className={styles.headerRow}>
              <h3 className={styles.title}>Ваш активный проект</h3>
            </div>
            <ProjectSkeleton style={{ minHeight: 200, borderRadius: 20 }} />
          </div>
        ) : activeProjects.length > 0 ? (
          <div className={styles.bigBlock}>
            <div className={styles.headerRow}>
              {
                activeProjects.length > 1
                  ? <h3 className={styles.title}>Ваши активные проекты</h3>
                  : <h3 className={styles.title}>Ваш активный проект</h3>
              }
            </div>
            {
              activeProjects.map((project) => (
                <StudentParticipatingProjectCard key={project.id} project={project}/>
              ))
            }
          </div>
        ) : allParticipating.length > 0 ? (
          <div className={styles.bigBlock}>
            <div className={styles.headerRow}>
              <h3 className={styles.title}>Активных проектов сейчас нет</h3>
            </div>
            <GreyFilledButton
              buttonText={'Перейти к истории проектов'}
              onClick={() => void navigate(ROUTES.ACTIVITY.MY_PROJECTS)}
            />
          </div>
        ) : null
      }

      <div className={styles.bigBlock}>
        <div className={styles.headerRow}>
          <h3 className={styles.lightTitle}>
            Другие проекты платформы
          </h3>
        </div>
        <div className={styles.projectsContainer}>
          <ProjectsGrid
            type={'recruiting'}
            excludeProjectIds={participatingIds}
          />
          <GreyFilledButton
            buttonText={'Смотреть все проекты'}
            onClick={
              () => {
                navigate(ROUTES.PROJECTS.RECRUITMENT)
              }
            }
          />
        </div>

      </div>
    </section>
  )
}
