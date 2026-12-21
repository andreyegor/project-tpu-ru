import { useMemo } from 'react';
import { resolveProjectGrading, type ProjectGradingStatus } from './projectGrading';
import { useProjectSprints, useSprintsGradingStatus } from '../api';

export interface ProjectGradingResult extends ProjectGradingStatus {
  isLoading: boolean;
  isError: boolean;
}

export const useProjectGrading = (
  projectId: string,
  enabled: boolean = true
): ProjectGradingResult => {
  // Локальная дата в YYYY-MM-DD
  const today = useMemo(() => new Date().toLocaleDateString('sv-SE'), []);

  const sprintsQuery = useProjectSprints(projectId, enabled && !!projectId);

  const startedSprintIds = useMemo(() => {
    if (!enabled || !sprintsQuery.data) return [];
    return sprintsQuery.data
      .filter(s => s.startDate <= today)
      .map(s => s.id);
  }, [enabled, sprintsQuery.data, today]);

  const gradingsQuery = useSprintsGradingStatus(
    projectId,
    startedSprintIds,
    enabled && startedSprintIds.length > 0
  );

  const result = useMemo<ProjectGradingResult>(() => {
    if (!enabled || !projectId) {
      return {
        state: 'Closed',
        unratedCount: 0,
        isLoading: false,
        isError: false,
      };
    }

    const isLoading = sprintsQuery.isLoading || gradingsQuery.isLoading;
    const isError = sprintsQuery.isError || gradingsQuery.isError;

    const sprints = sprintsQuery.data ?? [];
    const gradings = gradingsQuery.data ?? [];

    if (isLoading) {
      return {
        state: 'Closed',
        unratedCount: 0,
        isLoading: true,
        isError: false,
      };
    }

    if (isError || sprints.length === 0) {
      return {
        state: 'Closed',
        unratedCount: 0,
        isLoading: false,
        isError,
      };
    }

    return { ...resolveProjectGrading(sprints, gradings, today), isLoading: false, isError: false };
  }, [
    enabled,
    projectId,
    sprintsQuery.isLoading,
    sprintsQuery.isError,
    sprintsQuery.data,
    gradingsQuery.isLoading,
    gradingsQuery.isError,
    gradingsQuery.data,
    today,
  ]);

  return result;
};
