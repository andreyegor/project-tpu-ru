import {useParams} from 'react-router-dom';
import {useMediaQuery} from "usehooks-ts";
import {useProjectDetails} from '@/entities/project';
import {MOBILE_BREAKPOINT} from "@/shared/lib";
import { MobileLayoutProjectPage } from './MobileLayoutProjectPage';
import { DesktopLayoutProjectPage } from './DesktopLayoutProjectPage';
import { ProjectPageSkeleton } from './ProjectPageSkeleton';

export function ProjectPage() {
  // Один брейкпоинт с шапкой и панелью: иначе на 769-1199 показывался бы десктопный
  // макет без панели, хотя шапка уже мобильная.
  const isMobile = useMediaQuery(`(max-width: ${MOBILE_BREAKPOINT - 1}px)`);

  const { id } = useParams<{ id: string }>();
  const { data: project, isLoading, isError } = useProjectDetails(id || '');

  if (isLoading) return <ProjectPageSkeleton isMobile={isMobile} />;
  if (isError || !project) return <div style={{ padding: 40 }}>Проект не найден</div>;

  return (
    isMobile ? (
      <MobileLayoutProjectPage project={project} />
    ) : (
      <DesktopLayoutProjectPage project={project} />
    )
  );
}
