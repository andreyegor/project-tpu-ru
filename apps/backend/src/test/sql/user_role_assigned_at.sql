-- Run with psql -f apps/backend/src/test/sql/user_role_assigned_at.sql
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path = pg_temp;
CREATE TEMP TABLE user_roles (
    user_id INT NOT NULL,
    role_id INT NOT NULL,
    PRIMARY KEY (user_id, role_id)
);
CREATE TEMP TABLE user_roles_catalog (role_id INT PRIMARY KEY, role_name TEXT);
INSERT INTO user_roles_catalog VALUES (1, 'Mentor'), (2, 'Student');
INSERT INTO user_roles VALUES (10, 1);

\ir ../../main/resources/db/migration/V15_182__user_role_assigned_at.sql

-- Same insert as UserDoobie.createOrUpdateRole, including a legacy assignment.
INSERT INTO user_roles (user_id, role_id) VALUES (10, 1), (20, 1), (30, 2)
ON CONFLICT (user_id, role_id) DO NOTHING;

DO $$
BEGIN
    IF (SELECT assigned_at FROM user_roles WHERE user_id = 10) IS NOT NULL THEN
        RAISE EXCEPTION 'Unknown grant time was backfilled';
    END IF;
    IF (SELECT count(*) FROM user_roles WHERE assigned_at BETWEEN transaction_timestamp() AND clock_timestamp()) <> 2 THEN
        RAISE EXCEPTION 'Both new roles must have a grant time';
    END IF;
END $$;

-- Replay September grants and an October save without any project data.
UPDATE user_roles SET assigned_at = '2026-09-30 23:59:59+07' WHERE user_id IN (20, 30);
INSERT INTO user_roles (user_id, role_id, assigned_at) VALUES (20, 1, '2026-10-02 12:00+07')
ON CONFLICT (user_id, role_id) DO NOTHING;

CREATE TEMP VIEW mentor_grants AS
SELECT user_id, assigned_at FROM user_roles JOIN user_roles_catalog USING (role_id)
WHERE role_name = 'Mentor';

DO $$
BEGIN
    IF (SELECT array_agg(user_id) FROM mentor_grants
        WHERE assigned_at >= '2026-09-01 00:00+07' AND assigned_at < '2026-10-01 00:00+07')
        IS DISTINCT FROM ARRAY[20] THEN
        RAISE EXCEPTION 'Expected only mentor 20 in September';
    END IF;
    IF EXISTS (SELECT FROM mentor_grants
               WHERE assigned_at >= '2026-10-01 00:00+07' AND assigned_at < '2026-11-01 00:00+07') THEN
        RAISE EXCEPTION 'Repeated save counted as an October grant';
    END IF;
END $$;
ROLLBACK;
