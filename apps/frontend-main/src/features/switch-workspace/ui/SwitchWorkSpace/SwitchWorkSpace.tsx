import { useState, useRef, useCallback, useLayoutEffect, useEffect } from 'react';
import styles from './SwitchWorkSpace.module.css';
import { useNavigate, useLocation } from 'react-router-dom';
import { ROUTES } from '@/shared/config';
import { saveReturnTo } from '@/shared/lib';
import { useAuthStore } from "@/entities/user";
import type { AuthStatus } from "@/entities/user";
import { NavMyPlatformIcon, NavProjectsIcon, NavResearchFlaskIcon } from '@/shared/ui/icons';

type Tab = 'projects' | 'mySpace' | null;

const getActiveTab = (path: string): Tab => {
  if (path.startsWith(ROUTES.PROFILE.BASE)) {
    return null;
  }
  if (path.startsWith(ROUTES.PROJECTS.BASE) && !path.startsWith(ROUTES.PROJECTS.CREATE)) {
    return 'projects';
  }
  if (
    path === ROUTES.MAIN ||
    path.startsWith(ROUTES.ACTIVITY.BASE) ||
    path.startsWith(ROUTES.MANAGE.BASE) ||
    path.startsWith(ROUTES.MODERATION.BASE) ||
    path.startsWith(ROUTES.PROJECTS.CREATE)
  ) {
    return 'mySpace';
  }
  return null;
};

export default function SwitchWorkSpace() {
  const location = useLocation();
  const navigate = useNavigate();
  const status = useAuthStore(state => state.status);

  const [clickedTab, setClickedTab] = useState<Tab | undefined>(undefined);
  const [selectorStyle, setSelectorStyle] = useState({ left: 0, width: 0, opacity: 0 });

  const navRef = useRef<HTMLElement>(null);
  const projectsRef = useRef<HTMLButtonElement>(null);
  const mySpaceRef = useRef<HTMLButtonElement>(null);

  const pathTab = getActiveTab(location.pathname);
  const active = clickedTab !== undefined ? clickedTab : pathTab;

  useEffect(() => {
    setClickedTab(undefined);
  }, [location.pathname]);

  const measure = useCallback(() => {
    const el = active === 'projects' ? projectsRef.current : active === 'mySpace' ? mySpaceRef.current : null;
    if (el) {
      setSelectorStyle({
        left: el.offsetLeft,
        width: el.offsetWidth,
        opacity: 1
      });
    } else {
      setSelectorStyle(prev => ({ ...prev, opacity: 0 }));
    }
  }, [active]);

  useLayoutEffect(() => {
    measure();

    const el = active === 'projects' ? projectsRef.current : active === 'mySpace' ? mySpaceRef.current : null;
    const observer = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(() => measure()) : null;

    if (observer) {
      if (navRef.current) observer.observe(navRef.current);
      if (el) observer.observe(el);
    }

    let cancelled = false;
    if (document.fonts?.ready) {
      void document.fonts.ready.then(() => {
        if (!cancelled) measure();
      });
    }

    window.addEventListener('resize', measure);

    return () => {
      cancelled = true;
      observer?.disconnect();
      window.removeEventListener('resize', measure);
    };
  }, [active, measure]);

  const handleClick = (nextActive: Tab, route: string, authStatus: AuthStatus, requireAuth: boolean) => {
    setClickedTab(nextActive);
    if (requireAuth && authStatus === 'unauthenticated') {
      saveReturnTo(route);
      navigate(ROUTES.LOGIN);
    } else {
      navigate(route);
    }
  };

  return (
    <nav ref={navRef} className={styles.body} aria-label="Основная навигация">
      <div
        className={styles.selector}
        style={{ left: selectorStyle.left, width: selectorStyle.width, opacity: selectorStyle.opacity }}
      />
      <button
        type="button"
        className={`${styles.button} ${styles.catalog} ${active === 'projects' ? styles.active : ''}`}
        ref={projectsRef}
        aria-current={active === 'projects' ? 'page' : undefined}
        onClick={() => handleClick('projects', ROUTES.PROJECTS.RECRUITMENT, status, false)}
      >
        <NavProjectsIcon className={styles.icon} aria-hidden="true" />
        Проекты
      </button>
      <button
        type="button"
        className={`${styles.button} ${styles.mySpace} ${active === 'mySpace' ? styles.active : ''}`}
        ref={mySpaceRef}
        aria-current={active === 'mySpace' ? 'page' : undefined}
        onClick={() => handleClick('mySpace', ROUTES.MAIN, status, true)}
      >
        <NavMyPlatformIcon className={styles.icon} aria-hidden="true" />
        Моя Платформа
      </button>
      <button
        type="button"
        disabled
        className={`${styles.button} ${styles.research}`}
      >
        <NavResearchFlaskIcon className={styles.icon} aria-hidden="true" />
        Исследования
      </button>
    </nav>
  );
}
