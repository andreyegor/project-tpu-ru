import styles from "./DesktopLayoutProjectPage.module.css";
import { ProfileWidget } from './profile-widget/ProfileWidget';
import { KeyPoints } from './key-points/KeyPoints';
import { LinkContainer } from "@/shared/ui/small-widgets/link-block";
import clsx from "clsx";
import { ProjectInfo } from './project-info/ProjectInfo';
import { ProjectPrd } from './project-prd/ProjectPrd';
import { FreeCompetencies } from '@/widgets/free-competencies';
import { ProjectTeam } from './project-team/ProjectTeam';
import ShareIcon from '@/shared/ui/icons/share.svg?react';
import IdIcon from '@/shared/ui/icons/id.svg?react';
import MoreIcon from '@/shared/ui/icons/more.svg?react'
import { useEffect, useRef, useState } from "react";
import type { ProjectCardData } from "@/entities/project";
import { useProjectTeam } from "@/entities/project";
import { getPublicProjectStatus } from "@/entities/project";
import { useUserById, UserRowSkeleton } from "@/entities/user";
import { ProjectPublicStatusLabel } from "@/entities/project";
import { PopupMenu } from "@/shared/ui/popup-menu";
import { usePlatformFinder } from "@/entities/platforms";
import { useMemo } from "react";
import { BackLink } from "@/shared/ui/back-link";
import { ROUTES } from "@/shared/config";
import { copyToClipboard } from "@/shared/lib";
import { resolveExternalLinkLabel } from "../lib/resolveExternalLinkLabel";

interface ProjectPageProps {
  project: ProjectCardData
}

export const DesktopLayoutProjectPage = ({ project }: ProjectPageProps) => {
  // TODO
  const { data: owner } = useUserById(project.ownerId)
  const { data: teamMembers = [], isLoading: isTeamLoading } = useProjectTeam(project.id)
  const [isIdCopied, setIsIdCopied] = useState(false)
  const [isLinkCopied, setIsLinkCopied] = useState(false)

  const leftWidgetsRef = useRef<HTMLDivElement>(null);
  const projectsInfoRef = useRef<HTMLDivElement>(null);
  const rightWidgetsRef = useRef<HTMLDivElement>(null);

  const titleLabelRef = useRef<HTMLDivElement>(null)
  const titleTextRef = useRef<HTMLHeadingElement>(null)

  const [isScrolling, setIsScrolling] = useState(true);

  useEffect(() => {
    const label = titleLabelRef.current
    const text = titleTextRef.current

    if (!label || !text) return;

    const checkOverflow = () => {
      const availableWidth = label.clientWidth - 32;
      const hasOverflow = text.offsetWidth > availableWidth;
      setIsScrolling(hasOverflow);
    }

    checkOverflow()

    const resizeObserver = new ResizeObserver(() => checkOverflow())
    resizeObserver.observe(label)

    return () => resizeObserver.disconnect()
  }, [project]);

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

  const programmaticScrolls = useRef(new WeakSet<HTMLElement>());

  const handleScroll = (e: React.UIEvent<HTMLElement>) => {
    const target = e.currentTarget;

    if (programmaticScrolls.current.has(target)) {
      programmaticScrolls.current.delete(target);
      return;
    }

    const scrollTop = target.scrollTop;

    if (leftWidgetsRef.current && target !== leftWidgetsRef.current) {
      if (leftWidgetsRef.current.scrollTop !== scrollTop) {
        programmaticScrolls.current.add(leftWidgetsRef.current);
        leftWidgetsRef.current.scrollTop = scrollTop;
      }
    }
    if (projectsInfoRef.current && target !== projectsInfoRef.current) {
      if (projectsInfoRef.current.scrollTop !== scrollTop) {
        programmaticScrolls.current.add(projectsInfoRef.current);
        projectsInfoRef.current.scrollTop = scrollTop;
      }
    }
    if (rightWidgetsRef.current && target !== rightWidgetsRef.current) {
      if (rightWidgetsRef.current.scrollTop !== scrollTop) {
        programmaticScrolls.current.add(rightWidgetsRef.current);
        rightWidgetsRef.current.scrollTop = scrollTop;
      }
    }
  };

  return (
    <div className={styles.main}>
      <BackLink fallback={ROUTES.PROJECTS.RECRUITMENT} className={styles.headerLeft} />

      <aside className={styles.leftWidgets} ref={leftWidgetsRef} onScroll={handleScroll}>

        {owner ? (
          <ProfileWidget
            userId={owner.id}
            last_name={owner.meta.lastName}
            first_name={owner.meta.firstName}
            role="Менеджер данного проекта"
            avatarSrc={owner.profilePicture}
          />
        ) : (
          <UserRowSkeleton />
        )}

        <KeyPoints
          checkpoints={project.checkpoints?.checkpoints.map(c => ({
            title: c.title,
            deadline: c.deadline.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' })
          }))}
        />

        {links.length > 0 && <LinkContainer links={links} />}

      </aside>

      <div className={clsx(styles.title)} ref={titleLabelRef}>
        <div
          className={isScrolling ? styles.marqueeContent : styles.marqueeContentStatic}
        >
          <h1
            className={styles.titleText}
            ref={titleTextRef}
          >
            {project.meta.title}
          </h1>

          {isScrolling && (
            <>
              <span className={styles.dot} aria-hidden="true">  </span>
              <span className={styles.titleText} aria-hidden="true">
                {project.meta.title}
              </span>
              <span className={styles.dot} aria-hidden="true">  </span>
            </>
          )}
        </div>
      </div>

      <div className={styles.projectsInfo} ref={projectsInfoRef} onScroll={handleScroll}>

        <ProjectInfo data={project} />

        <div className={styles.projectPrdBlock}>
          <ProjectPrd PRD={project.prdMeta} />
        </div>

      </div>

      <aside className={styles.idBlock}>

        <button
          type="button"
          className={styles.share}
          onClick={() => {
            void copyToClipboard(window.location.href)
            setIsLinkCopied(true)
            setTimeout(() => setIsLinkCopied(false), 2000)
          }}
        >
          <ShareIcon />
          {isLinkCopied ? 'Ссылка скопирована' : 'Поделиться проектом'}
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
      </aside>

      <aside className={styles.rightWidgets} ref={rightWidgetsRef} onScroll={handleScroll}>

        <div className={styles.projectStatus}>
          <span className={styles.statusLabel}>Статус:</span>
          <ProjectPublicStatusLabel status={getPublicProjectStatus(project)} />
        </div>

        <FreeCompetencies roles={project.roles} project={project} />

        <ProjectTeam
          project={project}
          list={teamMembers}
          isLoading={isTeamLoading}
          openFreeCompetency={() => {
            rightWidgetsRef.current?.scrollTo({ top: 0, behavior: 'smooth' })
          }}
        />

      </aside>
    </div>
  )
}
