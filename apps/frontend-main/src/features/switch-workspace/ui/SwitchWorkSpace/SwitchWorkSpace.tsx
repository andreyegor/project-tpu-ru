import { useState, useRef, useEffect } from 'react';
import styles from './SwitchWorkSpace.module.css';
import { useNavigate, useLocation } from 'react-router-dom';
import { ROUTES } from '@/shared/config';
import { saveReturnTo } from '@/shared/lib';
import { useAuthStore } from "@/entities/user";
import type { AuthStatus } from "@/entities/user";
import { NavMyPlatformIcon, NavProjectsIcon, NavResearchFlaskIcon } from '@/shared/ui/icons';

export default function SwitchWorkSpace() {
  type Tab = 'projects' | 'mySpace' | null;
  const [active, setActive] = useState<Tab>(null);
  const [selectorStyle, setSelectorStyle] = useState({ left: 0, width: 0, opacity: 0 });

  const navigate = useNavigate();
  const location = useLocation();
  const status = useAuthStore(state => state.status)

  const refs = {
    projects: useRef<HTMLButtonElement>(null),
    mySpace: useRef<HTMLButtonElement>(null),
  };

  const path = location.pathname;

  useEffect(() => {
    let currentActive: Tab = null;
    
    if (path.startsWith(ROUTES.PROFILE.BASE)) {
      currentActive = null;
    } else if (path.startsWith(ROUTES.PROJECTS.BASE) && !path.startsWith(ROUTES.PROJECTS.CREATE)) {
      currentActive = 'projects';
    } else if (
      path === ROUTES.MAIN || 
      path.startsWith(ROUTES.ACTIVITY.BASE) ||
      path.startsWith(ROUTES.MANAGE.BASE) ||
      path.startsWith(ROUTES.MODERATION.BASE) ||
      path.startsWith(ROUTES.PROJECTS.CREATE)
    ) {
      currentActive = 'mySpace';
    }
    
    setActive(currentActive);

    const el = currentActive ? refs[currentActive].current : null;

    if (el) {
      setSelectorStyle({
        left: el.offsetLeft,
        width: el.offsetWidth,
        opacity: 1
      });
    } else {
      setSelectorStyle(prev => ({ ...prev, opacity: 0 }));
    }
  }, [path]);


  const handleClick = (nextActive: Tab, route: string, authStatus: AuthStatus, requireAuth: boolean) => {
    setActive(nextActive)
    if (requireAuth && authStatus !== 'authenticated') {
      saveReturnTo(route)
      navigate(ROUTES.LOGIN)
    } else {
      navigate(route)
    }
  }

  return (
    <nav className={styles.body} aria-label="Основная навигация">
      <div
          className={styles.selector}
          style={{ left: selectorStyle.left, width: selectorStyle.width, opacity: selectorStyle.opacity }}
      />
      <button
        type="button"
        className={`${styles.button} ${styles.catalog} ${active === 'projects' ? styles.active : ''}`}
        ref={refs.projects}
        aria-current={active === 'projects' ? 'page' : undefined}
        onClick={() => handleClick('projects', ROUTES.PROJECTS.RECRUITMENT, status, false)}
      >
        <NavProjectsIcon className={styles.icon} aria-hidden="true" />
        Проекты
      </button>
      <button
        type="button"
        className={`${styles.button} ${styles.mySpace} ${active === 'mySpace' ? styles.active : ''}`}
        ref={refs.mySpace}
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