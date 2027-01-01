-- Only user_roles grants access. Keep periods independent of cascading deletes.
CREATE TABLE user_role_periods (
    period_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id INT NOT NULL,
    role_id INT NOT NULL,
    granted_at TIMESTAMPTZ,
    grant_source TEXT NOT NULL,
    granted_by INT,
    revoked_at TIMESTAMPTZ,
    revoke_source TEXT,
    revoked_by INT,
    CHECK ((granted_at IS NULL) = (grant_source = 'legacy')),
    CHECK (revoked_at >= granted_at),
    CHECK ((revoked_at IS NULL) = (revoke_source IS NULL))
);

CREATE UNIQUE INDEX user_role_periods_open ON user_role_periods (user_id, role_id)
    WHERE revoked_at IS NULL;
CREATE INDEX user_role_periods_by_role ON user_role_periods (role_id, user_id, period_id);

-- Hold the lock through trigger installation so concurrent grants and revocations cannot be lost.
LOCK TABLE user_roles IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO user_role_periods (user_id, role_id, grant_source)
SELECT user_id, role_id, 'legacy' FROM user_roles;

CREATE FUNCTION record_user_role_change() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    source_name TEXT := COALESCE(NULLIF(current_setting('app.role_source', true), ''), 'sql');
    actor_id INT := NULLIF(current_setting('app.role_actor', true), '')::INT;
    changed_at TIMESTAMPTZ := clock_timestamp();
BEGIN
    IF TG_OP = 'UPDATE' AND NEW IS NOT DISTINCT FROM OLD THEN
        RETURN NULL;
    END IF;
    IF TG_OP <> 'INSERT' THEN
        UPDATE user_role_periods
        SET revoked_at = changed_at, revoke_source = source_name, revoked_by = actor_id
        WHERE user_id = OLD.user_id AND role_id = OLD.role_id AND revoked_at IS NULL;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Missing open period for user %, role %', OLD.user_id, OLD.role_id;
        END IF;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        INSERT INTO user_role_periods (user_id, role_id, granted_at, grant_source, granted_by)
        VALUES (NEW.user_id, NEW.role_id, changed_at, source_name, actor_id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER user_role_change AFTER INSERT OR UPDATE OF user_id, role_id OR DELETE ON user_roles
FOR EACH ROW EXECUTE FUNCTION record_user_role_change();

-- Keep a legacy first period even when the role is later reissued with a known date.
CREATE VIEW mentor_first_grants AS
SELECT DISTINCT ON (p.user_id) p.user_id, p.granted_at
FROM user_role_periods p
JOIN user_roles_catalog c USING (role_id)
WHERE c.role_name = 'Mentor'
ORDER BY p.user_id, p.period_id;
