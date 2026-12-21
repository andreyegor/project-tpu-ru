import { useEffect, useMemo, useState } from 'react';
import styles from './InviteUserModal.module.css';
import { TeamUserCard } from "@/entities/user";
import { useSearchUsers } from "@/entities/user";
import { isActiveParticipatingProject, useProjects } from '@/entities/project';
import type { Application } from "@/entities/application";
import {Avatar} from "@/entities/user";
import { Modal } from '@/shared/ui/modals/modal';
import SadIcon from '@/shared/ui/icons/sad_face.svg?react';
import CrossIcon from '@/shared/ui/icons/cross.svg?react';
import { InviteActionButton } from '../invite-action-button/InviteActionButton';
import { getInvitationAction } from '../../model/getInvitationAction';
import { SmallSearchField } from "@/shared/ui/small-search-field";
import { useDebounce } from "@/shared/lib";
import { ImageSkeleton, Skeleton, TextSkeleton } from "@/shared/ui/skeleton";

interface InviteUserModalProps {
  isOpen: boolean;
  onClose: () => void;
  roleName: string;
  roleId?: string;
  projectId?: string;
  teamUserIds?: number[];
  applications?: Application[];
  onInvite?: (user: { id: number; name: string}) => void;
  onAcceptApplication?: (applicationId: string) => void;
}

export const InviteUserModal = ({
  isOpen,
  onClose,
  roleName,
  roleId,
  projectId,
  teamUserIds,
  applications,
  onInvite,
  onAcceptApplication,
}: InviteUserModalProps) => {
  const [query, setQuery] = useState('');
  const debouncedQuery = useDebounce(query.trim(), 300);

  const { data: allProjectsData } = useProjects({ limit: 100 }, isOpen);
  const allProjects = allProjectsData?.projects ?? [];

  const occupiedUserIdsInOtherProjects = useMemo(() => {
    const set = new Set<number>();
    for (const p of allProjects) {
      if (projectId && String(p.id) === String(projectId)) {
        continue;
      }
      if (!isActiveParticipatingProject(p)) {
        continue;
      }
      for (const role of p.roles ?? []) {
        for (const uid of role.placeUserIds ?? []) {
          set.add(uid);
        }
      }
    }
    return set;
  }, [allProjects, projectId]);

  const currentTeamSet = useMemo(() => new Set(teamUserIds ?? []), [teamUserIds]);

  const { data, isLoading } = useSearchUsers(debouncedQuery, {
    enabled: isOpen && Boolean(debouncedQuery),
  });

  const users = data?.users ?? [];

  const filteredUsers = useMemo(() => {
    if (!query.trim()) return [];
    if (query.trim() === debouncedQuery) {
      return users;
    }
    const q = query.trim().toLowerCase();
    return users.filter(
      (u) =>
        u.meta.name.toLowerCase().includes(q) ||
        u.id.includes(q) ||
        u.email.toLowerCase().includes(q)
    );
  }, [users, query, debouncedQuery]);

  useEffect(() => {
    if (!isOpen) {
      setQuery('');
    }
  }, [isOpen]);

  const clearQuery = () => {
    setQuery('');
  };

  const hasSearch = Boolean(query.trim());
  const isSearching = hasSearch && (isLoading || query.trim() !== debouncedQuery);

  return (
    <Modal isOpen={isOpen} onClose={onClose} variant="transparent">
      <div className={styles.topBlock}>
        <div className={styles.header}>
          <h2 className={styles.title}>Пригласить пользователя в компетенцию {roleName}</h2>
          <button className={styles.closeButton} onClick={onClose} type="button">
            <CrossIcon className={styles.closeIcon} />
          </button>
        </div>

        <SmallSearchField
          placeholder="Введите имя или фамилию пользователя"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
      </div>

      {hasSearch && (
        <div className={styles.bottomBlock}>
          {isSearching && filteredUsers.length === 0 ? (
            <div className={styles.scrollContainer} aria-busy="true">
              {[1, 2, 3].map((i) => (
                <div key={i} aria-hidden="true" style={{ width: '100%' }}>
                  <div className={styles.userCard}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                      <ImageSkeleton width="48px" height="48px" borderRadius="50%" />
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                        <TextSkeleton width="140px" height="16px" />
                        <TextSkeleton width="90px" height="12px" />
                      </div>
                    </div>
                    <Skeleton width="100px" height="34px" borderRadius="6px" />
                  </div>
                  {i < 3 && <div className={styles.divider} />}
                </div>
              ))}
            </div>
          ) : filteredUsers.length > 0 ? (
            <div className={styles.scrollContainer}>
              {filteredUsers.map((user, index) => {
                const competencies = user.competencies ?? [];
                const candidateId = Number(user.id);

                const action = getInvitationAction(
                  candidateId,
                  roleId,
                  applications ?? [],
                  currentTeamSet.has(candidateId) || occupiedUserIdsInOtherProjects.has(candidateId),
                );

                let handleAction: (() => void) | undefined;
                if (action.type === 'FeedbackResponse') {
                  handleAction = () => {
                    onAcceptApplication?.(action.applicationId);
                    onClose();
                  };
                } else if (action.type === 'Invite') {
                  handleAction = () => {
                    onInvite?.({ id: candidateId, name: user.meta.name });
                    onClose();
                  };
                }

                return (
                  <div key={user.id}>
                    <div className={styles.userCard}>
                      <TeamUserCard
                        userId={user.id}
                        firstName={user.meta.firstName}
                        lastName={user.meta.lastName}
                        course={user.grade}
                        roles={competencies}
                        nameStyle={'normal'}
                        nameTextStyle={'bodyText'}
                        nameSubtextStyle={"OS-12-350"}
                        avatar={
                          <Avatar userId={user.id} picture={user.profilePicture} fallbackType={'user'} size={'48px'} strokeColor={'grey'}/>
                        }
                      />

                      <InviteActionButton
                        type={action.type}
                        onClick={handleAction}
                      />
                    </div>
                    {index < filteredUsers.length - 1 && <div className={styles.divider} />}
                  </div>
                );
              })}
            </div>
          ) : (
            <>
              <SadIcon />
              <div className={styles.emptyBlock} onClick={clearQuery}>
                <p className={styles.emptyState}>Пользователей с таким именем не найдено</p>
                <button type="button">Очистить поиск</button>
              </div>
            </>
          )}
        </div>
      )}
    </Modal>
  );
};
