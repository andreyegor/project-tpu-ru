-- Keep identifiers even when a role or project is deleted by cascade.
CREATE TABLE project_team_periods (
    period_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id VARCHAR(8) NOT NULL,
    role_id VARCHAR(16) NOT NULL,
    user_id INT NOT NULL,
    joined_at TIMESTAMPTZ NOT NULL,
    left_at TIMESTAMPTZ,
    CHECK (left_at >= joined_at)
);

CREATE UNIQUE INDEX project_team_periods_active
    ON project_team_periods (role_id, user_id) WHERE left_at IS NULL;
CREATE INDEX project_team_periods_by_project
    ON project_team_periods (project_id, joined_at);

-- Block concurrent seat changes until both backfill and trigger are in place.
LOCK TABLE project_role_places IN SHARE ROW EXCLUSIVE MODE;

INSERT INTO project_team_periods (project_id, role_id, user_id, joined_at)
SELECT r.project_id, p.role_id, p.user_id, p.joined_at
FROM project_role_places p JOIN project_roles r USING (role_id);

CREATE FUNCTION record_project_team_period() RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO project_team_periods (project_id, role_id, user_id, joined_at)
        VALUES ((SELECT project_id FROM project_roles WHERE role_id = NEW.role_id),
                NEW.role_id, NEW.user_id, NEW.joined_at);
    ELSE
        UPDATE project_team_periods SET left_at = clock_timestamp()
        WHERE role_id = OLD.role_id AND user_id = OLD.user_id AND left_at IS NULL;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Missing active team period for role %, user %', OLD.role_id, OLD.user_id;
        END IF;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER project_role_places_history
AFTER INSERT OR DELETE ON project_role_places
FOR EACH ROW EXECUTE FUNCTION record_project_team_period();
