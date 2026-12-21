import { useState, useMemo } from "react";
import { useNavigate } from "react-router-dom";
import styles from './MobileLayoutProjectPage.module.css'
import { MyApplicationsSheet, ProjectActionPanel } from '@/widgets/project-action-panel';
import { FreeCompetencies } from '@/widgets/free-competencies';
import { Drawer } from '@/shared/ui/drawer';
import { isActiveApplication, myApplicationsParams, useApplications } from '@/entities/application';
import { getProjectDates, type ProjectCardData, typeProjectsLabel, useProjectTeam } from "@/entities/project";
import { getPublicProjectStatus } from "@/entities/project";
import { usePlatformFinder } from "@/entities/platforms";
import { useIsProfileFilled, useAuthStore, useMe, useUserById, UserRowSkeleton } from "@/entities/user";
import { useModalStore } from "@/shared/model";
import { ProjectPublicStatusLabel } from "@/entities/project";
import { FloatingPanel } from "@/shared/ui/floating-panel";
import { ProjectInfo } from './project-info/ProjectInfo';
import { SegmentedSwitch } from "@/shared/ui/segmented-tabs";
import { ProfileWidget } from './profile-widget/ProfileWidget';
import { ProjectTeam } from './project-team/ProjectTeam';
import { KeyPoints } from './key-points/KeyPoints';
import { LinkContainer } from "@/shared/ui/small-widgets/link-block";
import { ProjectPrd } from './project-prd/ProjectPrd';
import { PopupMenu } from "@/shared/ui/popup-menu";
import { ROUTES } from "@/shared/config";
import { copyToClipboard } from "@/shared/lib";
import { resolveExternalLinkLabel } from "../lib/resolveExternalLinkLabel";
import IdIcon from '@/shared/ui/icons/id.svg?react';
import ShareIcon from '@/shared/ui/icons/share.svg?react';
import MoreIcon from '@/shared/ui/icons/more.svg?react'
import UpIcon from '@/shared/ui/icons/up.svg?react';

interface ProjectPageProps {
  project: ProjectCardData
}


export const MobileLayoutProjectPage = ({ project }: ProjectPageProps) => {

  // TODO
  const { data: owner } = useUserById(project.ownerId)
  const { data: teamMembers = [], isLoading: isTeamLoading } = useProjectTeam(project.id)
  const [activeTab, setActiveTab] = useState<'about' | 'team'>('about');
  const [isIdCopied, setIsIdCopied] = useState(false);

  const [isDrawerOpen, setDrawerOpen] = useState(false);
  const [blockedBy, setBlockedBy] = useState<'guest' | 'profile' | null>(null);
  const [isApplicationsOpen, setApplicationsOpen] = useState(false);
  const navigate = useNavigate();
  const openModal = useModalStore(state => state.openModal);
  const { data: me } = useMe();
  const authStatus = useAuthStore(state => state.status);
  const { isProfileFilled } = useIsProfileFilled();
  const { data: applications } = useApplications(myApplicationsParams(project.id), authStatus === 'authenticated');
  const myApplications = (applications?.applications ?? []).filter(isActiveApplication);

  const options = [
    { value: 'about', label: 'О проекте' },
    { value: 'team', label: 'Трек и команда' }
  ] as const;

  const { platformsData, findPlatformName } = usePlatformFinder();

  const links = useMemo(() => {
    const result: { title: string; link: string; service: string }[] = [];

    const getServiceName = (item: { platformId: string; name?: string; url: string }) => {
      const found = findPlatformName(item.platformId);
      const declared = found && found !== 'Unknown' ? found : item.name;
      return resolveExternalLinkLabel(item.url, declared);
    };

    if (project.repository) {
      project.repository.forEach(item => {
        result.push({ title: 'Репозиторий', service: getServiceName(item), link: item.url });
      });
    }

    if (project.taskTracker) {
      project.taskTracker.forEach(item => {
        result.push({ title: 'Таск-трекер', service: getServiceName(item), link: item.url });
      });
    }

    const otherLinks = project.otherPlatforms || project.designEnvironment;
    if (otherLinks) {
      otherLinks.forEach(item => {
        result.push({ title: 'Прочее', service: getServiceName(item), link: item.url });
      });
    }

    return result;
  }, [project, platformsData, findPlatformName]);

  const checkpoints = useMemo(() => {
    return (project.checkpoints?.checkpoints || []).map(c => ({
      title: c.title,
      deadline: c.deadline instanceof Date
        ? c.deadline.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' })
        : new Date(c.deadline).toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' })
    }));
  }, [project.checkpoints]);

  return (
    <div className={styles.main} >

      <span className={styles.topElement} id={'top'}></span>

      <div className={styles.topBlock} >
        <div className={styles.leftTopBlock}>
          {typeProjectsLabel(project.type)}
          <ProjectPublicStatusLabel status={getPublicProjectStatus(project)} />
        </div>

        <div className={styles.rightTopBlock}>
          <button
            type="button"
            className={styles.iconButton}
            aria-label="Поделиться проектом"
            onClick={() => {
              if (typeof navigator !== 'undefined' && typeof navigator.share === 'function') {
                void navigator.share({
                  title: project.meta.title,
                  url: window.location.href,
                }).catch(() => {})
              } else {
                void copyToClipboard(window.location.href)
              }
            }}
          >
            <ShareIcon />
          </button>
          <PopupMenu
            trigger={<button
              type="button"
              className={styles.moreMenuButton}
              aria-label="Дополнительно"
            >
              <MoreIcon />
            </button>}
          >
            <PopupMenu.Row
              onClick={() => {
                void copyToClipboard(project.id)
                setIsIdCopied(true)
                setTimeout(() => setIsIdCopied(false), 2000)
              }}
              title={isIdCopied ? 'ID скопирован!' : 'Скопировать ID'}
            >
              <IdIcon />
            </PopupMenu.Row>
          </PopupMenu>
        </div>
      </div>

      <h1 className={styles.title}>
        {project.meta.title}
      </h1>

      <ProjectInfo data={project} />

      <div className={styles.mainBlock}>
        <SegmentedSwitch
          options={options}
          activeTab={activeTab}
          onChange={setActiveTab}
        />
        <div className={styles.widgetList}>
          {
            activeTab === 'about' ? (
              <div className={styles.prdBlock}>
                <ProjectPrd PRD={project.prdMeta} />
              </div>
            ) : (
              <>
                {owner ? (
                  <ProfileWidget
                    userId={owner.id}
                    last_name={owner?.meta?.lastName ?? ''}
                    first_name={owner?.meta?.firstName ?? ''}
                    role="Менеджер данного проекта"
                    avatarSrc={owner?.profilePicture}
                  />
                ) : (
                  <UserRowSkeleton />
                )}
                <ProjectTeam
                  project={project}
                  list={teamMembers}
                  isLoading={isTeamLoading}
                  openFreeCompetency={() => setDrawerOpen(true)}
                />
                {checkpoints.length > 0 && (
                  <KeyPoints
                    checkpoints={checkpoints}
                  />
                )}
                {links.length > 0 && <LinkContainer links={links} />}
              </>
            )
          }
        </div>
      </div>

      <button
        type="button"
        className={styles.upButton}
        onClick={() => {
          document.getElementById('top')?.scrollIntoView({ behavior: 'smooth' })
          window.scrollTo({ top: 0, behavior: 'smooth' })
        }}
      >
        <UpIcon />
        Наверх
      </button>

      <ProjectActionPanel
        project={project}
        isProfileFilled={isProfileFilled}
        onOpenCompetencies={() => setDrawerOpen(true)}
        onOpenApplications={() => setApplicationsOpen(true)}
        onBlocked={setBlockedBy}
        onShowPoints={() => {
          const myId = me ? Number(me.id) : null
          const myRole = (myId !== null ? project.roles.find(r => r.placeUserIds?.includes(myId)) : undefined) ?? project.roles[0]
          const deadline = getProjectDates(project.checkpoints?.checkpoints ?? []).closure
          openModal('MY_PROJECT_HOURS', {
            projectId: project.id,
            title: project.meta.title,
            competency: {
              id: myRole?.roleTypeId ?? myRole?.roleId ?? '',
              name: myRole?.meta.name ?? 'Участник',
            },
            deadline,
          })
        }}
        onShare={() => {
          if (typeof navigator !== 'undefined' && typeof navigator.share === 'function') {
            void navigator.share({
              title: project.meta.title,
              url: window.location.href,
            }).catch(() => {})
          } else {
            void copyToClipboard(window.location.href)
          }
        }}
      />

      {blockedBy && (
        <FloatingPanel.Hint
          title={blockedBy === 'profile' ? 'Заполните профиль для отклика на проект' : undefined}
          text={
            blockedBy === 'profile'
              ? 'Для подачи заявки необходимо заполнить блок «О себе» и указать свои навыки. Это поможет наставнику оценить вашу кандидатуру.'
              : 'Откликаться на проекты могут только зарегистрированные пользователи.'
          }
          actionText={blockedBy === 'profile' ? 'Перейти к заполнению' : 'Войти в аккаунт'}
          onAction={() => void navigate(blockedBy === 'profile' ? ROUTES.PROFILE.BASE : ROUTES.LOGIN)}
          onClose={() => setBlockedBy(null)}
        />
      )}

      <Drawer isOpen={isDrawerOpen} onClose={() => setDrawerOpen(false)}>
        <FreeCompetencies roles={project.roles} project={project} />
      </Drawer>

      <Drawer isOpen={isApplicationsOpen} onClose={() => setApplicationsOpen(false)}>
        <MyApplicationsSheet project={project} applications={myApplications} />
      </Drawer>
    </div>
  )
}
