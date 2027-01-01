-- Keep identifiers as snapshots even when the role or project is later deleted.
CREATE TABLE project_team_events (
    event_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id VARCHAR(8) NOT NULL,
    user_id INT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type = 'Excluded'),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    initiated_by INT NOT NULL,
    reason TEXT
);

CREATE INDEX project_team_events_member_idx ON project_team_events (project_id, user_id);

-- The event timestamp is the common end of all periods closed by this action.
CREATE TABLE project_team_ended_periods (
    event_id BIGINT NOT NULL REFERENCES project_team_events (event_id),
    role_id VARCHAR(16) NOT NULL,
    joined_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (event_id, role_id)
);
