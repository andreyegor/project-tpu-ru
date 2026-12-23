\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path = pg_catalog;
DO $$
BEGIN
    IF current_database() <> 'mydb' OR current_user <> 'postgres'
       OR current_setting('server_version_num')::integer / 10000 <> 18 THEN
        RAISE EXCEPTION 'Expected postgres on PostgreSQL 18 in mydb';
    END IF;
END $$;
\ir analyst.sql

-- Не создавать представления от имени суперпользователя.
GRANT USAGE, CREATE ON SCHEMA analytics TO project_app;
SET LOCAL ROLE project_app;
CREATE OR REPLACE VIEW analytics.project_counts WITH (security_barrier = true) AS
    SELECT t.type_name AS project_type, s.status_name AS status, count(*) AS project_count
    FROM public.projects p
    JOIN public.project_types_catalog t USING (type_id)
    JOIN public.project_statuses_catalog s USING (status_id)
    GROUP BY t.type_name, s.status_name;

CREATE OR REPLACE VIEW analytics.application_counts WITH (security_barrier = true) AS
    SELECT s.application_status_name AS status, count(*) AS application_count
    FROM public.project_role_applications a
    JOIN public.project_role_applications_statuses_catalog s USING (application_status_id)
    GROUP BY s.application_status_name;
RESET ROLE;
REVOKE CREATE ON SCHEMA analytics FROM project_app;
GRANT SELECT ON analytics.project_counts, analytics.application_counts TO project_analyst;
COMMIT;
