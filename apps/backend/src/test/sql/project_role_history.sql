-- Run with psql -f against a local database with V3 or later.
\set ON_ERROR_STOP on
BEGIN;
CREATE SCHEMA role_history_test;
SET LOCAL search_path = role_history_test;
CREATE TABLE project_roles (LIKE public.project_roles INCLUDING ALL);
INSERT INTO project_roles (project_id, role_id, role_type_id, min_places_count, places_count)
VALUES ('project', 'role', 'type1', 1, 2);

\ir ../../main/resources/db/migration/V15__project_role_history.sql

DO $$
DECLARE
    baseline TIMESTAMPTZ;
    applied TIMESTAMPTZ;
    removed TIMESTAMPTZ;
BEGIN
    SELECT valid_from INTO STRICT baseline FROM project_role_history;
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('project', baseline - interval '1 microsecond'));

    UPDATE project_roles SET places_count = 2;
    ASSERT (SELECT count(*) FROM project_role_history) = 1;

    UPDATE project_roles SET places_count = 4;
    SELECT valid_from INTO STRICT applied FROM project_role_history WHERE valid_to IS NULL;
    UPDATE project_roles SET min_places_count = 2;
    UPDATE project_roles SET role_type_id = 'type2';
    DELETE FROM project_roles;
    SELECT valid_to INTO STRICT removed FROM project_role_history WHERE role_type_id = 'type2';

    ASSERT (SELECT count(*) FROM project_role_history) = 4;
    ASSERT (SELECT 100 / places_count FROM project_role_plan_at('project', baseline)) = 50;
    ASSERT (SELECT places_count FROM project_role_plan_at('project', applied - interval '1 microsecond')) = 2;
    ASSERT (SELECT 100 / places_count FROM project_role_plan_at('project', applied)) = 25;
    ASSERT (SELECT role_type_id = 'type1' AND min_places_count = 1
            FROM project_role_plan_at('project', applied));
    ASSERT (SELECT role_type_id = 'type2' AND min_places_count = 2 AND places_count = 4
            FROM project_role_plan_at('project', removed - interval '1 microsecond'));
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('project', removed));
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('other', applied));
END;
$$;

SAVEPOINT before_insert;
INSERT INTO project_roles (project_id, role_id, role_type_id, min_places_count, places_count)
VALUES ('project', 'added', 'type1', 1, 3);
DO $$ BEGIN
    ASSERT (SELECT places_count FROM project_role_history WHERE role_id = 'added') = 3;
END $$;
ROLLBACK TO before_insert;
DO $$ BEGIN
    ASSERT NOT EXISTS (SELECT FROM project_role_history WHERE role_id = 'added');
END $$;
ROLLBACK;
