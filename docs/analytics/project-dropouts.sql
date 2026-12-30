-- Один проект в текущем статусе NotImplemented — одна строка.
CREATE OR REPLACE TEMP VIEW project_dropouts AS
SELECT p.project_id,
       prior.status_name AS previous_status,
       exit.changed_at AS dropped_at,
       exit.source,
       CASE WHEN exit.source = 'job' AND prior.status_name = 'RecruitmentCompleted'
            THEN 'no_participants' END AS reason,
       completion.changed_at AS completed_at
FROM projects p
JOIN project_statuses_catalog current_status USING (status_id)
LEFT JOIN LATERAL (
    SELECT h.event_id, h.previous_status_id, h.changed_at, h.source
    FROM project_status_history h
    WHERE h.project_id = p.project_id AND h.new_status_id = p.status_id
      AND h.previous_status_id IS NOT NULL
    ORDER BY h.event_id DESC
    LIMIT 1
) exit ON true
LEFT JOIN project_statuses_catalog prior ON prior.status_id = exit.previous_status_id
LEFT JOIN LATERAL (
    SELECT h.changed_at
    FROM project_status_history h
    WHERE h.project_id = p.project_id AND h.event_id < exit.event_id
      AND h.new_status_id = prior.status_id AND h.previous_status_id IS NOT NULL
    ORDER BY h.event_id DESC
    LIMIT 1
) completion ON prior.status_name = 'Completed'
WHERE current_status.status_name = 'NotImplemented';
