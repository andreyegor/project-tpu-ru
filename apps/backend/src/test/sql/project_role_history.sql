-- Run with psql -f on a local PostgreSQL database. No application data required.
\set ON_ERROR_STOP on
BEGIN;
CREATE SCHEMA role_history_test;
SET LOCAL search_path = role_history_test;
SET LOCAL plpgsql.check_asserts = on;

CREATE TABLE projects (
    project_id VARCHAR(8) PRIMARY KEY,
    status_id INT,
    deleted_at TIMESTAMPTZ
);
CREATE TABLE project_roles (
    project_id VARCHAR(8) REFERENCES projects ON DELETE CASCADE,
    role_id VARCHAR(16) PRIMARY KEY,
    role_type_id VARCHAR(16) NOT NULL,
    min_places_count INT NOT NULL,
    places_count INT NOT NULL,
    deleted_at TIMESTAMPTZ
);
INSERT INTO projects (project_id) VALUES ('project'), ('other'), ('old');
INSERT INTO project_roles (project_id, role_id, role_type_id, min_places_count, places_count)
VALUES ('project', 'role', 'type1', 1, 2),
       ('project', 'removed', 'type1', 1, 1),
       ('old', 'archived', 'type1', 1, 2);
UPDATE project_roles SET deleted_at = clock_timestamp() WHERE role_id = 'removed';
UPDATE projects SET deleted_at = clock_timestamp() WHERE project_id = 'old';

\ir ../../main/resources/db/migration/V20__project_role_history.sql

DO $$
DECLARE
    baseline TIMESTAMPTZ;
    applied TIMESTAMPTZ;
    removed TIMESTAMPTZ;
    archived TIMESTAMPTZ;
BEGIN
    SELECT valid_from INTO STRICT baseline FROM project_role_history;
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('project', baseline - interval '1 microsecond'));

    UPDATE project_roles SET places_count = 2 WHERE role_id = 'role';
    UPDATE project_roles SET places_count = 3 WHERE role_id = 'removed';
    ASSERT (SELECT count(*) FROM project_role_history) = 1;

    UPDATE project_roles SET places_count = 4 WHERE role_id = 'role';
    SELECT valid_from INTO STRICT applied FROM project_role_history WHERE valid_to IS NULL;
    UPDATE project_roles SET min_places_count = 2 WHERE role_id = 'role';
    UPDATE project_roles SET role_type_id = 'type2' WHERE role_id = 'role';
    UPDATE project_roles SET deleted_at = clock_timestamp() WHERE role_id = 'role'
    RETURNING deleted_at INTO removed;

    ASSERT (SELECT count(*) FROM project_role_history) = 4;
    ASSERT (SELECT 100 / places_count FROM project_role_plan_at('project', baseline)) = 50;
    ASSERT (SELECT places_count FROM project_role_plan_at('project', applied - interval '1 microsecond')) = 2;
    ASSERT (SELECT 100 / places_count FROM project_role_plan_at('project', applied)) = 25;
    ASSERT (SELECT role_type_id = 'type1' AND min_places_count = 1 FROM project_role_plan_at('project', applied));
    ASSERT (SELECT role_type_id = 'type2' AND min_places_count = 2 AND places_count = 4
            FROM project_role_plan_at('project', removed - interval '1 microsecond'));
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('project', removed));
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('other', applied));

    INSERT INTO project_roles (project_id, role_id, role_type_id, min_places_count, places_count)
    VALUES ('project', 'first', 'type1', 1, 3),
           ('project', 'second', 'type2', 1, 5),
           ('other', 'third', 'type1', 1, 2);
    UPDATE projects SET status_id = 5 WHERE project_id = 'project';
    ASSERT (SELECT count(*) FROM project_role_plan_at('project', clock_timestamp())) = 2;
    UPDATE projects SET deleted_at = clock_timestamp() WHERE project_id = 'project'
    RETURNING deleted_at INTO archived;
    ASSERT (SELECT count(*) FROM project_role_plan_at('project', archived - interval '1 microsecond')) = 2;
    ASSERT NOT EXISTS (SELECT FROM project_role_plan_at('project', archived));
    ASSERT (SELECT count(*) FROM project_role_plan_at('other', archived)) = 1;
    ASSERT (SELECT valid_to FROM project_role_history WHERE role_id = 'role' AND role_type_id = 'type2') = removed;

    BEGIN
        UPDATE project_roles SET places_count = 12 WHERE role_id = 'first';
        RAISE EXCEPTION 'A deleted project accepted a new role plan';
    EXCEPTION WHEN foreign_key_violation THEN NULL;
    END;
    DELETE FROM projects WHERE project_id = 'project';
    ASSERT (SELECT count(*) FROM project_role_history WHERE project_id = 'project') = 6;
    ASSERT (SELECT count(*) FROM project_role_plan_at('project', archived - interval '1 microsecond')) = 2;
    DELETE FROM project_roles WHERE role_id = 'third';
    ASSERT NOT EXISTS (SELECT FROM project_role_history WHERE valid_to IS NULL);
END;
$$;

SAVEPOINT before_insert;
INSERT INTO project_roles (project_id, role_id, role_type_id, min_places_count, places_count)
VALUES ('other', 'added', 'type1', 1, 3);
DO $$ BEGIN
    ASSERT (SELECT places_count FROM project_role_history WHERE role_id = 'added') = 3;
END $$;
ROLLBACK TO before_insert;
DO $$ BEGIN
    ASSERT NOT EXISTS (SELECT FROM project_role_history WHERE role_id = 'added');
END $$;
ROLLBACK;
