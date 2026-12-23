-- Внутри транзакции bootstrap.sql или reports.sql. Права на новые таблицы
-- никому не выдаём автоматически, а существующие выдачи PUBLIC снимаем.
ALTER ROLE project_analyst IN DATABASE mydb SET search_path = pg_catalog, analytics;
ALTER ROLE project_analyst IN DATABASE mydb SET default_transaction_read_only = on;
REVOKE ALL ON SCHEMA public, cron, analytics FROM PUBLIC, project_analyst;
REVOKE ALL ON ALL TABLES IN SCHEMA public, analytics FROM PUBLIC, project_analyst;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public, analytics FROM PUBLIC, project_analyst;
REVOKE EXECUTE ON ALL ROUTINES IN SCHEMA analytics FROM PUBLIC, project_analyst;
GRANT USAGE ON SCHEMA analytics TO project_analyst;

-- Снять также глобальные default ACL. REVOKE IN SCHEMA не отменяет их.
ALTER DEFAULT PRIVILEGES FOR ROLE project_app, project_admin, postgres
    REVOKE ALL ON TABLES FROM PUBLIC, project_analyst;
ALTER DEFAULT PRIVILEGES FOR ROLE project_app, project_admin, postgres IN SCHEMA public, analytics
    REVOKE ALL ON TABLES FROM PUBLIC, project_analyst;
ALTER DEFAULT PRIVILEGES FOR ROLE project_app, project_admin, postgres
    REVOKE EXECUTE ON ROUTINES FROM PUBLIC, project_analyst;
ALTER DEFAULT PRIVILEGES FOR ROLE project_app, project_admin, postgres IN SCHEMA public, analytics
    REVOKE EXECUTE ON ROUTINES FROM PUBLIC, project_analyst;

-- Не полагаться на default_transaction_read_only: клиент может его отключить.
-- Большие объекты создаются через функции pg_catalog даже без CREATE в схеме.
REVOKE EXECUTE ON FUNCTION pg_catalog.lo_create(oid), pg_catalog.lo_creat(integer),
    pg_catalog.lo_from_bytea(oid, bytea) FROM PUBLIC, project_analyst;

DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_auth_members WHERE member = 'project_analyst'::regrole)
       OR EXISTS (SELECT FROM pg_shdepend WHERE refclassid = 'pg_authid'::regclass
                   AND refobjid = 'project_analyst'::regrole AND deptype = 'o')
       OR EXISTS (SELECT FROM pg_database WHERE datallowconn AND datname <> 'mydb'
                   AND has_database_privilege('project_analyst', oid, 'CONNECT'))
       OR has_database_privilege('project_analyst', 'mydb', 'CREATE,TEMPORARY')
       OR EXISTS (SELECT FROM pg_namespace WHERE nspname NOT IN ('pg_catalog', 'information_schema')
                   AND (has_schema_privilege('project_analyst', oid, 'CREATE')
                    OR (nspname <> 'analytics' AND has_schema_privilege('project_analyst', oid, 'USAGE'))))
    THEN
        RAISE EXCEPTION 'Review analyst memberships, owned objects and database/schema access';
    END IF;
END $$;
