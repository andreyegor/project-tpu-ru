import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useBlocker } from 'react-router-dom';
import styles from './MyProfile.module.css';
import { ProfileHeader } from '@/widgets/profile-header';
import { MyInterests } from "@/features/my-interests";
import { AboutMe } from "@/features/about-me";
import { MyCompetenciesList } from "@/features/my-competencies";
import { Portfolio } from "@/features/portfolio";
import { useSkillsStore } from '@/features/my-competencies';
import { useAuthStore, useMe } from '@/entities/user';
import EyeIcon from '@/shared/ui/icons/eye.svg?react';
import { useModalStore } from '@/shared/model';
import { BackLink } from '@/shared/ui/back-link';
import { ROUTES } from '@/shared/config';

import { MyProfileSkeleton } from './ui/MyProfileSkeleton';

type EditBlock = 'aboutMe' | 'interests' | 'competencies';
type EditorState = { hasUnsavedChanges: boolean };

export const MyProfile = () => {
  const navigate = useNavigate();
  const authStatus = useAuthStore(s => s.status);
  const { data: user, isLoading, isError } = useMe();
  const [editing, setEditing] = useState<(EditorState & { block: EditBlock }) | null>(null);
  const activeEditBlock = editing?.block;
  const { openModal, closeModal } = useModalStore();

  const updateEditor = useCallback((block: EditBlock, state: EditorState | null) => {
    setEditing(current => {
      if (!state) return current?.block === block ? null : current;
      return { block, ...state };
    });
  }, []);
  const updateBio = useCallback((state: EditorState | null) => updateEditor('aboutMe', state), [updateEditor]);
  const updateInterests = useCallback((state: EditorState | null) => updateEditor('interests', state), [updateEditor]);
  const updateCompetencies = useCallback((state: EditorState | null) => updateEditor('competencies', state), [updateEditor]);

  useEffect(() => {
    return () => {
      useSkillsStore.getState().cancelEditing();
    };
  }, []);

  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      authStatus === 'authenticated' &&
      Boolean(editing?.hasUnsavedChanges) &&
      currentLocation.pathname !== nextLocation.pathname
  );

  useEffect(() => {
    if (blocker.state === 'blocked') {
      openModal('CONFIRM_CANCEL', {
        title: 'У вас есть несохраненные изменения',
        description: 'Если вы покинете страницу, они будут безвозвратно потеряны. Вы уверены, что хотите уйти?',
        cancelText: 'Покинуть страницу',
        confirmText: 'Вернуться к редактированию',
        onDecline: () => {
          closeModal();
          useSkillsStore.getState().cancelEditing();
          blocker.proceed?.();
          setEditing(null);
        },
        onConfirm: () => {
          closeModal();
          blocker.reset?.();
        }
      });
    }
  }, [blocker, openModal, closeModal]);

  if (authStatus !== 'authenticated') {
    return null;
  }

  if (isLoading || (!user && !isError)) {
    return <MyProfileSkeleton />;
  }

  if (isError || !user) {
    return (
      <div className={styles.mainContent}>
        <BackLink fallback={ROUTES.MAIN} className={styles.headerLeft} />
        <section className={styles.pageTitle}>
          <h2>Мой профиль</h2>
        </section>
        <section className={styles.profile}>
          <p style={{ padding: 24, color: 'var(--color-gray-600)' }}>Не удалось загрузить данные профиля</p>
        </section>
      </div>
    );
  }

  return (
    <div className={styles.mainContent}>
      <BackLink fallback={ROUTES.MAIN} className={styles.headerLeft} />

      <section className={styles.pageTitle}>
        <h2>Мой профиль</h2>
      </section>

      <section className={styles.see} onClick={() => void navigate(`${ROUTES.PROFILE.BASE}/${user.id}`)}>
        <EyeIcon/>
        <p>
          Посмотреть опубликованный вид
        </p>
      </section>

      <section className={styles.profile}>
        <div style={{ opacity: activeEditBlock ? 0.5 : 1, pointerEvents: activeEditBlock ? 'none' : 'auto', transition: 'opacity 0.2s' }}>
          <ProfileHeader data={user} links={user.meta.messengers} />
        </div>
        <div className={styles.body}>
          <div style={{ opacity: (activeEditBlock && activeEditBlock !== 'aboutMe') ? 0.5 : 1, pointerEvents: (activeEditBlock && activeEditBlock !== 'aboutMe') ? 'none' : 'auto', transition: 'opacity 0.2s', flex: 1 }}>
            <AboutMe
              MAX_LENGTH={500}
              MIN_LENGTH={100}
              bio={user.meta.bio}
              className={styles.wid}
              onEditStateChange={updateBio}
            />
          </div>
          <div style={{ opacity: (activeEditBlock && activeEditBlock !== 'interests') ? 0.5 : 1, pointerEvents: (activeEditBlock && activeEditBlock !== 'interests') ? 'none' : 'auto', transition: 'opacity 0.2s', flex: 1 }}>
            <MyInterests
              MAX_LENGTH={500}
              MIN_LENGTH={100}
              interests={user.meta.interests}
              className={styles.wid}
              onEditStateChange={updateInterests}
            />
          </div>
          <div style={{ opacity: (activeEditBlock && activeEditBlock !== 'competencies') ? 0.5 : 1, pointerEvents: (activeEditBlock && activeEditBlock !== 'competencies') ? 'none' : 'auto', transition: 'opacity 0.2s', flex: 1 }}>
            <MyCompetenciesList savedSkills={user.meta.skills} onEditStateChange={updateCompetencies} />
          </div>
          <div style={{ opacity: activeEditBlock ? 0.5 : 1, pointerEvents: activeEditBlock ? 'none' : 'auto', transition: 'opacity 0.2s', flex: 1 }}>
            <Portfolio firstValue={user.meta.portfolioLink} />
          </div>
        </div>
      </section>
    </div>
  );
};
