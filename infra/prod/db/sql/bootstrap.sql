\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path = pg_catalog;
DO $$
BEGIN
    IF current_database() <> 'mydb' OR current_user <> 'postgres'
       OR current_setting('server_version_num')::integer / 10000 <> 18
       OR current_setting('cron.database_name', true) IS DISTINCT FROM 'mydb' THEN
        RAISE EXCEPTION 'Expected postgres, PostgreSQL 18, mydb and pg_cron configured for mydb';
    END IF;
    IF EXISTS (
        SELECT FROM pg_class
        WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'p', 'S')
          AND pg_get_userbyid(relowner) <> 'project_app'
    ) THEN
        RAISE EXCEPTION 'Review existing table and sequence owners before enabling project_app';
    END IF;
END $$;

-- Только объекты расширений в public до первой миграции. Служебные таблицы
-- pg_cron живут в cron. Flyway 11 исключает объекты расширений из проверки пустоты.
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
CREATE EXTENSION IF NOT EXISTS vector SCHEMA public;
CREATE EXTENSION IF NOT EXISTS pg_cron;

SELECT format('CREATE ROLE %I NOLOGIN', name)
FROM (VALUES ('project_admin'), ('project_analyst'), ('project_app')) AS roles(name)
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec

ALTER ROLE project_admin NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE project_app NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE project_analyst NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
GRANT project_app TO project_admin WITH INHERIT FALSE, SET TRUE;
ALTER ROLE project_app IN DATABASE mydb SET search_path = public;

-- Кластер выделен только этому приложению. Администратору для DDL нужен SET ROLE.
REVOKE ALL ON DATABASE mydb FROM PUBLIC, project_app, project_admin, project_analyst;
REVOKE CONNECT ON DATABASE postgres, template1 FROM PUBLIC, project_analyst;
GRANT CONNECT ON DATABASE mydb TO project_app, project_admin, project_analyst;
REVOKE ALL ON SCHEMA public, cron FROM PUBLIC, project_analyst;
GRANT USAGE, CREATE ON SCHEMA public TO project_app;
GRANT USAGE ON SCHEMA cron TO project_app;
GRANT EXECUTE ON FUNCTION cron.schedule(text, text, text) TO project_app;

CREATE SCHEMA IF NOT EXISTS analytics AUTHORIZATION postgres;
\ir analyst.sql
COMMIT;
