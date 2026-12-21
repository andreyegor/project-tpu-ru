import styles from './CuratorWidget.module.css';
import { CuratorProjectCard, DraftProjectCard } from '@/features/platform-project-cards';
import { useProjectDraft } from '@/entities/project';
import { isActiveParticipatingProject, useCuratedProjects } from "@/entities/project";
import { useMe } from "@/entities/user";
import { ProjectSkeleton } from "@/shared/ui/skeleton";
import GradingReminder from '@/shared/assets/3d/Grading_Reminder.webp';
import { ClosingBanner } from "@/shared/ui/closing-banner";
import { useDismissibleBanner } from "@/shared/lib";
import { useModalStore } from "@/shared/model";

export const CuratorWidget = () => {

  const { data: user } = useMe()
  const { data: draft, isLoading: draftProjectLoading } = useProjectDraft()
  const { data: curatorData, isLoading: curatedProjectLoading } = useCuratedProjects({ limit: 100 })
  const gradingBannerKey = user?.id ? `banner:curator-grading-reminder:dismissed:${user.id}` : null
  const { isVisible: isBannerVisible, dismiss: dismissBanner } = useDismissibleBanner(gradingBannerKey)
  const openModal = useModalStore((state) => state.openModal)

  // Архив / NotImplemented / Completed / Rejected — только в истории, не в активных.
  const activeProjects = (curatorData?.projects ?? []).filter(isActiveParticipatingProject)

  return (
    <section className={styles.bodyContainer}>

      <ClosingBanner
        backgroundClass={styles.banner}
        title={'Не забывайте оценивать работу команды'}
        description={'Каждую неделю отмечайте результаты участников проекта. Если оценки не будут выставлены до конца спринта, оценивание проекта будет временно заблокировано.'}
        isBannerVisible={isBannerVisible}
        setIsBannerVisible={dismissBanner}
        image={GradingReminder}
        greenClickableLabelFun={() => openModal('GRADING_INFO')}
        greenClickableLabelText={'Узнать подробнее'}
      />
      {
        draft && (
          <div className={styles.bigBlock}>
            <div className={styles.headerRow}>
              <h3 className={styles.title}>Черновик проекта</h3>
            </div>

            {draftProjectLoading ? (
              <ProjectSkeleton/>
            ) : draft ? (
              <DraftProjectCard draft={draft} />
            ) : null}
          </div>
        )
      }
      <div className={styles.bigBlock}>
        <div className={styles.headerRow}>
          <h3 className={styles.title}>Проекты в управлении</h3>
        </div>
        <div className={styles.projectList}>
          {
            curatedProjectLoading ? (
              <>
                <ProjectSkeleton className={styles.skeleton}/>
                <ProjectSkeleton className={styles.skeleton}/>
              </>

            ) : activeProjects.length > 0 ? (
              activeProjects.map((project) => (
                <CuratorProjectCard key={project.id} project={project}/>
              ))
            ) : (
              <p className={styles.emptyActive}>Активных проектов сейчас нет</p>
            )
          }
        </div>
      </div>
    </section>
  )
}
