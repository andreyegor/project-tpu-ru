-- Identifiers are snapshots. Removing the project, role or user must not erase history.
CREATE TABLE project_team_events (
    event_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id VARCHAR(8) NOT NULL,
    user_id INT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type = 'Excluded'),
    occurred_at TIMESTAMPTZ NOT NULL,
    initiated_by INT NOT NULL,
    reason TEXT
);

CREATE INDEX project_team_events_member_idx ON project_team_events (project_id, user_id);

CREATE TABLE project_team_periods (
    period_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id VARCHAR(8) NOT NULL,
    role_id VARCHAR(16) NOT NULL,
    user_id INT NOT NULL,
    joined_at TIMESTAMPTZ NOT NULL,
    left_at TIMESTAMPTZ,
    exit_event_id BIGINT REFERENCES project_team_events (event_id),
    CHECK (left_at >= joined_at),
    CHECK (exit_event_id IS NULL OR left_at IS NOT NULL)
);

CREATE UNIQUE INDEX project_team_periods_active
    ON project_team_periods (role_id, user_id) WHERE left_at IS NULL;
CREATE INDEX project_team_periods_by_project
    ON project_team_periods (project_id, joined_at);
CREATE INDEX project_team_periods_exit
    ON project_team_periods (exit_event_id) WHERE exit_event_id IS NOT NULL;

-- Block seat changes until both the initial snapshot and the triggers are in place.
LOCK TABLE project_role_places IN SHARE ROW EXCLUSIVE MODE;

INSERT INTO project_team_periods (project_id, role_id, user_id, joined_at)
SELECT r.project_id, p.role_id, p.user_id, p.joined_at
FROM project_role_places p JOIN project_roles r USING (role_id);

CREATE FUNCTION open_project_team_period() RETURNS TRIGGER AS $$
BEGIN
    INSERT INTO project_team_periods (project_id, role_id, user_id, joined_at)
    VALUES ((SELECT project_id FROM project_roles WHERE role_id = NEW.role_id),
            NEW.role_id, NEW.user_id, NEW.joined_at);
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER project_role_places_joined
AFTER INSERT ON project_role_places
FOR EACH ROW EXECUTE FUNCTION open_project_team_period();

-- One DELETE may remove a student's seats on several roles. Record one exclusion
-- per student and project, and close every affected period at the same instant.
-- A raw or cascading DELETE without an actor just ends the corresponding periods.
CREATE FUNCTION close_project_team_periods() RETURNS TRIGGER AS $$
DECLARE
    actor INT := NULLIF(current_setting('app.team_exclusion_actor', true), '')::INT;
    explanation TEXT := NULLIF(current_setting('app.team_exclusion_reason', true), '');
    ended_at TIMESTAMPTZ := clock_timestamp();
    closed_count INT;
BEGIN
    WITH exclusions AS (
        INSERT INTO project_team_events (project_id, user_id, event_type, occurred_at, initiated_by, reason)
        SELECT DISTINCT p.project_id, p.user_id, 'Excluded', ended_at, actor, explanation
        FROM removed_seats s JOIN project_team_periods p USING (role_id, user_id)
        WHERE actor IS NOT NULL AND p.left_at IS NULL
        RETURNING project_id, user_id, event_id
    )
    UPDATE project_team_periods p
    SET left_at = ended_at,
        exit_event_id = (SELECT e.event_id FROM exclusions e
                         WHERE e.project_id = p.project_id AND e.user_id = p.user_id)
    FROM removed_seats s
    WHERE p.role_id = s.role_id AND p.user_id = s.user_id AND p.left_at IS NULL;

    GET DIAGNOSTICS closed_count = ROW_COUNT;
    IF actor IS NOT NULL AND closed_count <> (SELECT COUNT(*) FROM removed_seats) THEN
        RAISE EXCEPTION 'Missing open team period during exclusion';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER project_role_places_left
AFTER DELETE ON project_role_places
REFERENCING OLD TABLE AS removed_seats
FOR EACH STATEMENT EXECUTE FUNCTION close_project_team_periods();
