\set ON_ERROR_STOP on
BEGIN;
CREATE TEMP TABLE project_statuses_catalog (status_id int PRIMARY KEY, status_name text);
INSERT INTO project_statuses_catalog VALUES
    (1, 'Recruiting'), (2, 'RecruitmentCompleted'), (3, 'InProgress'),
    (4, 'Completed'), (5, 'NotImplemented');
CREATE TEMP TABLE projects (project_id text PRIMARY KEY, status_id int);
INSERT INTO projects VALUES
    ('recruit', 5), ('empty', 5), ('work', 5), ('done', 5),
    ('legacy', 5), ('initial', 5), ('active', 3);
CREATE TEMP TABLE project_status_history (
    event_id bigint GENERATED ALWAYS AS IDENTITY, project_id text,
    previous_status_id int, new_status_id int, changed_at timestamptz, source text
);
INSERT INTO project_status_history (project_id, previous_status_id, new_status_id, changed_at, source) VALUES
    ('recruit', 1, 5, '2026-01-01 UTC', 'manual'),
    ('empty', 2, 5, '2026-01-02 UTC', 'job'),
    ('work', 1, 5, '2026-01-03 UTC', 'manual'),
    ('work', 5, 3, '2026-01-03 UTC', 'sql'),
    ('work', 3, 5, '2026-01-03 UTC', 'manual'),
    ('done', 3, 4, '2026-01-04 UTC', 'job'),
    ('done', 4, 5, '2026-01-05 UTC', 'manual'),
    ('initial', NULL, 5, '2026-01-06 UTC', 'sql'),
    ('active', 3, 5, '2026-01-07 UTC', 'manual'),
    ('active', 5, 3, '2026-01-08 UTC', 'sql');

\ir project-dropouts.sql

CREATE TEMP TABLE expected (LIKE project_dropouts);
INSERT INTO expected VALUES
    ('recruit', 'Recruiting', '2026-01-01 UTC', 'manual', NULL, NULL),
    ('empty', 'RecruitmentCompleted', '2026-01-02 UTC', 'job', 'no_participants', NULL),
    ('work', 'InProgress', '2026-01-03 UTC', 'manual', NULL, NULL),
    ('done', 'Completed', '2026-01-05 UTC', 'manual', NULL, '2026-01-04 UTC'),
    ('legacy', NULL, NULL, NULL, NULL, NULL),
    ('initial', NULL, NULL, NULL, NULL, NULL);
DO $$
BEGIN
    IF EXISTS (
        (TABLE project_dropouts EXCEPT ALL TABLE expected)
        UNION ALL
        (TABLE expected EXCEPT ALL TABLE project_dropouts)
    ) THEN
        RAISE EXCEPTION 'Unexpected project dropouts: %', (SELECT json_agg(a) FROM project_dropouts a);
    END IF;
END $$;
ROLLBACK;
