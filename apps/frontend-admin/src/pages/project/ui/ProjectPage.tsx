import { useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import styles from './ProjectPage.module.css'
import { ProposalReviewCard } from '@/widgets/proposal-review'
import { EditCheckpointGroupButton } from '@/features/manage-checkpoints'
import {
  useRemoveProjectTeamMember,
  useSetProjectPromoted,
  useUnblockProject,
  useUpdateProjectStatus
} from '@/features/manage-project'
import {
  getAllowedStatusTransitions,
  getStatusTranslation,
  getTypeTranslation,
  statusRequiresComment,
  useProjectById,
  useProjectProposal,
  useProjectReview,
  useProjectTeam,
  type ProjectStatus
} from '@/entities/project'
import { USER_CAPABILITIES, hasCapability, useMe } from '@/entities/user'
import {
  AgreeButton,
  Card,
  ConfirmModal,
  EmptyState,
  LoadingState,
  ROUTES,
  userPath
} from '@/shared'

export function ProjectPage() {
  const { id = '' } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const { data: me } = useMe()

  const canPromote = hasCapability(me, USER_CAPABILITIES.CanPromoteProject)
  const canUnblock = hasCapability(me, USER_CAPABILITIES.CanUnblockProjects)
  const canManageTeams = hasCapability(me, USER_CAPABILITIES.CanManageAnyProjectTeams)
  const canReviewProjects = hasCapability(me, USER_CAPABILITIES.CanReviewProjects)
  const canViewAnyComment = hasCapability(me, USER_CAPABILITIES.CanViewAnyReviewComment)
  const canEditCheckpoints = hasCapability(me, USER_CAPABILITIES.CanEditCheckpoints)

  const detail = useProjectById(id, Boolean(id))
  const team = useProjectTeam(id, Boolean(id))
  const isOwner = Boolean(detail.data && me && detail.data.ownerId === me.id)
  const canViewComment = canViewAnyComment || isOwner
  const review = useProjectReview(id, Boolean(id) && canViewComment)
  const proposal = useProjectProposal(
    id,
    Boolean(id) && canReviewProjects && Boolean(detail.data?.hasPendingProposal)
  )

  const updateStatus = useUpdateProjectStatus(id)
  const promote = useSetProjectPromoted(id)
  const removeMember = useRemoveProjectTeamMember(id)
  const unblock = useUnblockProject(id)

  const [statusDraft, setStatusDraft] = useState<ProjectStatus | ''>('')
  const [comment, setComment] = useState('')
  const [statusError, setStatusError] = useState<string | null>(null)
  const [memberToRemove, setMemberToRemove] = useState<{ id: string; name: string } | null>(null)
  const [confirmUnblock, setConfirmUnblock] = useState(false)

  const navState = location.state as { from?: unknown } | null
  const backTo =
    typeof navState?.from === 'string' && navState.from.startsWith(ROUTES.PROJECTS)
      ? navState.from
      : ROUTES.PROJECTS

  if (!id) {
    return (
      <main className={styles.main}>
        <EmptyState tone='error' title='Не удалось загрузить проект' />
      </main>
    )
  }
  if (detail.isLoading) {
    return (
      <main className={styles.main}>
        <LoadingState variant='section' label='Загружаем проект...' />
      </main>
    )
  }
  if (detail.isError || !detail.data) {
    return (
      <main className={styles.main}>
        <EmptyState
          tone='error'
          title='Проект не найден'
          hint='Возможно, он был удалён или ссылка устарела'
        />
      </main>
    )
  }

  const project = detail.data
  const allowedNextStatuses = getAllowedStatusTransitions(
    project.status,
    me?.capabilities ?? []
  )
  const selectedStatus =
    statusDraft && allowedNextStatuses.includes(statusDraft) ? statusDraft : ''
  const needsComment = statusRequiresComment(selectedStatus)
  const canRemoveTeamMember = canManageTeams && project.status === 'recruiting'

  const submitStatus = () => {
    if (!selectedStatus) {
      setStatusError('Выберите новый статус')
      return
    }
    const trimmed = comment.trim()
    if (needsComment && !trimmed) {
      setStatusError('Для возврата на доработку или отклонения укажите причину')
      return
    }
    setStatusError(null)
    updateStatus.mutate(
      {
        status: selectedStatus,
        comment: needsComment ? trimmed : undefined
      },
      {
        onSuccess: () => {
          setComment('')
          setStatusDraft('')
        }
      }
    )
  }

  return (
    <main className={styles.main}>
      <button
        type='button'
        className={styles.back}
        onClick={() => {
          void navigate(backTo)
        }}
      >
        К списку проектов
      </button>

      <div className={styles.header}>
        <div className={styles.titleBlock}>
          <h2>{project.meta.title}</h2>
          <div className={styles.meta}>
            <span>{getStatusTranslation(project.status)}</span>
            <span className={styles.dot} />
            <span>{getTypeTranslation(project.type)}</span>
            <span className={styles.dot} />
            <span title={project.id}>{project.id}</span>
            {project.isPromoted ? (
              <>
                <span className={styles.dot} />
                <span>Promo</span>
              </>
            ) : null}
          </div>
        </div>
        {(canPromote || canUnblock) && (
          <div className={styles.actions}>
            {canPromote && (
              <AgreeButton
                type='button'
                isLoading={promote.isPending}
                onClick={() => promote.mutate(!project.isPromoted)}
              >
                {project.isPromoted ? 'Снять promo' : 'Продвинуть'}
              </AgreeButton>
            )}
            {canUnblock && (
              <button
                type='button'
                className={styles.ghost}
                onClick={() => setConfirmUnblock(true)}
              >
                Разблокировать timesheet
              </button>
            )}
          </div>
        )}
      </div>

      {canReviewProjects && project.hasPendingProposal && (
        <div style={{ marginBottom: 16 }}>
          {proposal.isLoading ? (
            <LoadingState variant='inline' label='Загружаем предложенные правки...' />
          ) : proposal.data ? (
            <ProposalReviewCard
              proposal={proposal.data}
              currentProject={project}
              showProjectLink={false}
            />
          ) : null}
        </div>
      )}

      <div className={styles.grid}>
        <div className={styles.stack}>
          <Card title='О проекте'>
            <p style={{ whiteSpace: 'pre-wrap' }}>{project.meta.description}</p>
            <dl style={{ marginTop: 12 }}>
              <div className={styles.kv}>
                <dt>Владелец</dt>
                <dd>
                  <Link to={userPath(project.ownerId)}>{project.ownerId}</Link>
                </dd>
              </div>
              <div className={styles.kv}>
                <dt>{project.partner.userPartnerId != null ? 'Внутренний заказчик' : 'Организация'}</dt>
                <dd>
                  {project.partner.userPartnerId != null ? (
                    <Link to={userPath(String(project.partner.userPartnerId))}>
                      {project.partner.name} · №{project.partner.userPartnerId}
                    </Link>
                  ) : project.partner.name || '—'}
                </dd>
              </div>
              <div className={styles.kv}>
                <dt>Основной тег</dt>
                <dd>{project.primaryTag.name}</dd>
              </div>
              <div className={styles.kv}>
                <dt>Теги</dt>
                <dd>
                  <div className={styles.badgeList}>
                    {(project.tags ?? []).length === 0
                      ? '—'
                      : (project.tags ?? []).map(tag => (
                          <span key={tag.id} className={styles.badge}>
                            {tag.name}
                          </span>
                        ))}
                  </div>
                </dd>
              </div>
            </dl>
          </Card>

          <Card title='Роли в проекте'>
            {(project.roles ?? []).length === 0 ? (
              <p className={styles.hint}>Роли не заданы</p>
            ) : (
              <>
                <div className={`${styles.roleRow} ${styles.roleHead}`}>
                  <span>Роль</span>
                  <span>Места</span>
                  <span>Мин.</span>
                  <span>Скиллы</span>
                </div>
                {(project.roles ?? []).map(role => (
                  <div key={role.roleId} className={styles.roleRow}>
                    <span>{role.roleType.name}</span>
                    <span>
                      {role.studentIds.length}/{role.placesCount}
                    </span>
                    <span>{role.minPlacesCount}</span>
                    <span>{role.skills.map(s => s.skillName).join(', ') || '—'}</span>
                  </div>
                ))}
              </>
            )}
          </Card>

          <Card title='Чекпоинты'>
            <div className={styles.checkpointHeader}>
              <p className={styles.hint}>
                {project.checkpointGroup.title
                  ? `Набор: ${project.checkpointGroup.title} (${project.checkpointGroup.id})`
                  : `ID набора: ${project.checkpointGroup.id}`}
              </p>
              {canEditCheckpoints && (
                <EditCheckpointGroupButton
                  group={project.checkpointGroup}
                  label='Редактировать'
                  note='Изменяет общий набор контрольных точек для этого проекта.'
                />
              )}
            </div>
            <div className={styles.stack}>
              {[
                ...project.checkpointGroup.checkpoints.map(cp => ({ ...cp, custom: false })),
                ...(project.customCheckpoints ?? []).map(cp => ({ ...cp, custom: true }))
              ]
                .sort((a, b) => a.deadline.getTime() - b.deadline.getTime())
                .map(cp => (
                  <div
                    key={`${cp.custom ? 'c' : 'g'}-${cp.title}-${cp.deadline.toISOString()}`}
                    className={styles.teamRow}
                  >
                    <strong>
                      {cp.title}
                      {cp.custom ? ' (custom)' : ''}
                    </strong>
                    <span className={styles.hint}>{cp.deadline.toLocaleDateString('ru-RU')}</span>
                  </div>
                ))}
            </div>
          </Card>
        </div>

        <div className={styles.stack}>
          <Card title='Смена статуса'>
            {allowedNextStatuses.length === 0 ? (
              <p className={styles.hint}>
                Для текущего статуса «{getStatusTranslation(project.status)}» нет доступных переходов.
              </p>
            ) : (
              <div className={styles.form}>
                <select
                  className={styles.select}
                  value={selectedStatus}
                  onChange={e => {
                    const next = e.target.value as ProjectStatus | ''
                    setStatusDraft(next)
                    setStatusError(null)
                    if (!statusRequiresComment(next)) {
                      setComment('')
                    }
                  }}
                >
                  <option value=''>Выберите новый статус</option>
                  {allowedNextStatuses.map(s => (
                    <option key={s} value={s}>
                      {getStatusTranslation(s)}
                    </option>
                  ))}
                </select>
                {needsComment && (
                  <>
                    <textarea
                      className={styles.textarea}
                      value={comment}
                      onChange={e => {
                        setComment(e.target.value)
                        if (statusError) setStatusError(null)
                      }}
                      placeholder='Укажите причину решения'
                    />
                    <p className={styles.hint}>
                      Комментарий обязателен для «На доработке» и «Отклонён»
                    </p>
                  </>
                )}
                {statusError ? <p className={styles.error}>{statusError}</p> : null}
                <AgreeButton
                  type='button'
                  isLoading={updateStatus.isPending}
                  disabled={!selectedStatus || (needsComment && !comment.trim())}
                  onClick={submitStatus}
                >
                  Обновить статус
                </AgreeButton>
              </div>
            )}
          </Card>

          <Card title='Комментарий модерации'>
            {!canViewComment ? (
              <p className={styles.hint}>Недостаточно прав для просмотра комментария модератора</p>
            ) : review.isLoading ? (
              <LoadingState variant='inline' label='Загружаем комментарий...' />
            ) : review.isError ? (
              <p className={styles.error}>Не удалось загрузить комментарий модератора</p>
            ) : (
              <p style={{ whiteSpace: 'pre-wrap' }}>{review.data?.comment || 'Комментариев нет'}</p>
            )}
          </Card>

          <Card title='Команда'>
            {team.isLoading ? <LoadingState variant='inline' label='Загружаем команду...' /> : null}
            {team.isError ? <p className={styles.error}>Не удалось загрузить команду</p> : null}
            {team.data && team.data.length === 0 ? (
              <p className={styles.hint}>В команде никого нет</p>
            ) : null}
            <div className={styles.stack}>
              {(team.data ?? []).map(member => (
                <div key={member.id} className={styles.teamRow}>
                  <div className={styles.teamInfo}>
                    <Link className={styles.teamName} to={userPath(member.id)}>
                      {member.name}
                    </Link>
                    <span className={styles.teamEmail}>{member.email}</span>
                  </div>
                  {canRemoveTeamMember && (
                    <button
                      type='button'
                      className={styles.danger}
                      onClick={() => setMemberToRemove({ id: member.id, name: member.name })}
                    >
                      Удалить
                    </button>
                  )}
                </div>
              ))}
            </div>
          </Card>
        </div>
      </div>

      <ConfirmModal
        isOpened={Boolean(memberToRemove)}
        isPending={removeMember.isPending}
        text={memberToRemove ? `Удалить ${memberToRemove.name} из команды проекта?` : undefined}
        onReject={() => setMemberToRemove(null)}
        onSubmit={() => {
          if (!memberToRemove) return
          removeMember.mutate(memberToRemove.id, {
            onSuccess: () => setMemberToRemove(null)
          })
        }}
      />

      <ConfirmModal
        isOpened={confirmUnblock}
        isPending={unblock.isPending}
        text='Снять блокировку выставления часов/оценки по этому проекту?'
        onReject={() => setConfirmUnblock(false)}
        onSubmit={() => {
          unblock.mutate(undefined, {
            onSuccess: () => setConfirmUnblock(false)
          })
        }}
      />
    </main>
  )
}
