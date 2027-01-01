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
    CHECK (granted_at IS NOT NULL OR grant_source = 'legacy'),
    CHECK (revoked_at >= granted_at),
    CHECK ((revoked_at IS NULL) = (revoke_source IS NULL))
);

CREATE UNIQUE INDEX user_role_periods_open ON user_role_periods (user_id, role_id)
    WHERE revoked_at IS NULL;

INSERT INTO user_role_periods (user_id, role_id, grant_source)
SELECT user_id, role_id, 'legacy' FROM user_roles;

CREATE FUNCTION record_user_role_change() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    source_name TEXT := COALESCE(NULLIF(current_setting('app.role_source', true), ''), 'sql');
    actor_id INT := NULLIF(current_setting('app.role_actor', true), '')::INT;
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO user_role_periods (user_id, role_id, granted_at, grant_source, granted_by)
        VALUES (NEW.user_id, NEW.role_id, clock_timestamp(), source_name, actor_id);
    ELSE
        UPDATE user_role_periods
        SET revoked_at = clock_timestamp(), revoke_source = source_name, revoked_by = actor_id
        WHERE user_id = OLD.user_id AND role_id = OLD.role_id AND revoked_at IS NULL;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Missing open period for user %, role %', OLD.user_id, OLD.role_id;
        END IF;
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER user_role_change AFTER INSERT OR DELETE ON user_roles
FOR EACH ROW EXECUTE FUNCTION record_user_role_change();
