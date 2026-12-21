import { useEffect, useRef, useState } from 'react';
import { useMediaQuery } from "usehooks-ts";
import { useLocation, useNavigationType } from "react-router-dom";
import styles from './Catalog.module.css'
import { ProjectsHeader } from '@/widgets/projects-header';
import { MobileSearchBar } from "@/widgets/mobile-search-bar";
import { ProjectsGrid } from '@/widgets/projects-grid';
import { Filter, SearchField, useFilterStore } from '@/features/filter';
import { useProjects } from '@/entities/project';
import { Drawer } from '@/shared/ui/drawer';
import { Pagination } from '@/shared/ui/Pagination';
import { MOBILE_BREAKPOINT } from "@/shared/lib";
import { ROUTES } from '@/shared/config';

const savedCatalogScroll = new Map<string, number>();

export const Catalog = () => {
  const location = useLocation();
  const navType = useNavigationType();
  const { tags, competencies, projectTypes, sort, isRelevanceSort, query, limit, page, setPage } = useFilterStore();

  const isInProgress = location.pathname === ROUTES.PROJECTS.IN_PROGRESS;
  const { data: paginationData } = useProjects({
    q: query,
    projectType: Array.from(projectTypes),
    tagId: Array.from(tags),
    roleTypeId: Array.from(competencies),
    status: isInProgress ? ['InProgress'] : ['Recruiting', 'RecruitmentCompleted'],
    sort: isRelevanceSort ? 'relevance' : sort,
    limit,
    offset: (page - 1) * limit,
  });
  const totalPages = paginationData?.total ? Math.max(1, Math.ceil(paginationData.total / limit)) : 1;

  const isMobile = useMediaQuery(`(max-width: ${MOBILE_BREAKPOINT - 1}px)`);
  const [isFilterDrawerOpen, setIsFilterDrawerOpen] = useState(false);
  const mainContentRef = useRef<HTMLDivElement>(null);
  const filterRef = useRef<HTMLDivElement>(null);
  const projectsRef = useRef<HTMLDivElement>(null);
  const prevPathnameRef = useRef(location.pathname);

  useEffect(() => {
    if (prevPathnameRef.current !== location.pathname) {
      prevPathnameRef.current = location.pathname;
      setPage(1);
      savedCatalogScroll.delete(location.pathname);
      projectsRef.current?.scrollTo({ top: 0 });
      filterRef.current?.scrollTo({ top: 0 });
      mainContentRef.current?.scrollTo({ top: 0 });
    }
  }, [location.pathname, setPage]);

  useEffect(() => {
    if (String(navType) !== 'POP' || !paginationData) return;
    const saved = savedCatalogScroll.get(location.pathname);
    if (!saved) return;
    const frame = requestAnimationFrame(() => {
      if (isMobile) {
        mainContentRef.current?.scrollTo({ top: saved });
      } else {
        projectsRef.current?.scrollTo({ top: saved });
        filterRef.current?.scrollTo({ top: saved });
      }
    });
    return () => cancelAnimationFrame(frame);
  }, [navType, paginationData, location.pathname, isMobile]);

  const programmaticScrolls = useRef(new WeakSet<HTMLElement>());

  const handleScroll = (e: React.UIEvent<HTMLElement>) => {
    const target = e.currentTarget;

    if (programmaticScrolls.current.has(target)) {
      programmaticScrolls.current.delete(target);
      return;
    }

    const scrollTop = target.scrollTop;
    savedCatalogScroll.set(location.pathname, scrollTop);

    if (filterRef.current && target !== filterRef.current) {
      if (filterRef.current.scrollTop !== scrollTop) {
        programmaticScrolls.current.add(filterRef.current);
        filterRef.current.scrollTop = scrollTop;
      }
    }

    if (projectsRef.current && target !== projectsRef.current) {
      if (projectsRef.current.scrollTop !== scrollTop) {
        programmaticScrolls.current.add(projectsRef.current);
        projectsRef.current.scrollTop = scrollTop;
      }
    }
  };

  const handleMobilePageSelect = (nextPage: number) => {
    setPage(nextPage);
    savedCatalogScroll.delete(location.pathname);
    mainContentRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const renderProjectGrid = () => {
    switch (location.pathname) {
      case ROUTES.PROJECTS.RECRUITMENT: {
        return <ProjectsGrid type='recruiting' filters />
      }
      case ROUTES.PROJECTS.IN_PROGRESS: {
        return <ProjectsGrid type='in-progress' filters />
      }
      default:
        return undefined
    }
  }

  return (
    <div
      className={styles.mainContent}
      ref={mainContentRef}
      onScroll={isMobile ? (e) => savedCatalogScroll.set(location.pathname, e.currentTarget.scrollTop) : undefined}
    >
      {isMobile ? (
        <>
          <MobileSearchBar onOpenFilters={() => setIsFilterDrawerOpen(true)} />
          <Drawer
            isOpen={isFilterDrawerOpen}
            onClose={() => setIsFilterDrawerOpen(false)}
            variant="gray50"
            sheetClassName={styles.filterDrawerSheet}
          >
            <div className={styles.filterDrawerContent}>
              <div className={styles.filterDrawerBody}>
                <Filter />
              </div>
            </div>
          </Drawer>
        </>
      ) : (
        <aside className={styles.searchPart}>
          <SearchField />
        </aside>
      )}
      <aside className={styles.filterPart} ref={filterRef} onScroll={handleScroll}>
        <Filter />
      </aside>
      <section className={styles.projectHeader}>
        <ProjectsHeader />
      </section>
      <section className={styles.projectsPart} ref={projectsRef} onScroll={handleScroll}>
        {renderProjectGrid()}
        {isMobile && totalPages > 1 && (
          <div className={styles.mobilePagination}>
            <Pagination currentPage={page} onPageSelect={handleMobilePageSelect} totalPages={totalPages} />
          </div>
        )}
      </section>
    </div>
  );
};
