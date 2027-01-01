-- Existing projects have no reliable transition timestamps. Record only new writes.
CREATE TABLE project_status_history (
    event_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id VARCHAR(8) NOT NULL REFERENCES projects(project_id) ON DELETE CASCADE,
    previous_status_id INT REFERENCES project_statuses_catalog(status_id),
    new_status_id INT NOT NULL REFERENCES project_statuses_catalog(status_id),
    changed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    source TEXT NOT NULL CHECK (source IN ('manual', 'job', 'sql')),
    actor_id INT REFERENCES users(user_id),
    CHECK ((source = 'manual') = (actor_id IS NOT NULL)),
    CHECK (previous_status_id IS DISTINCT FROM new_status_id)
);

CREATE INDEX project_status_history_project_idx ON project_status_history(project_id, event_id);

CREATE FUNCTION record_project_status() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    -- Transaction-local settings revert to an empty string on reused connections.
    actor TEXT := NULLIF(current_setting('app.project_status_actor', true), '');
BEGIN
    IF TG_OP = 'INSERT' OR OLD.status_id IS DISTINCT FROM NEW.status_id THEN
        INSERT INTO project_status_history (project_id, previous_status_id, new_status_id, source, actor_id)
        VALUES (NEW.project_id, OLD.status_id, NEW.status_id,
                CASE WHEN actor IS NULL THEN 'sql' WHEN actor = 'job' THEN 'job' ELSE 'manual' END,
                NULLIF(actor, 'job')::int);
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER project_status_changed
AFTER INSERT OR UPDATE OF status_id ON projects
FOR EACH ROW EXECUTE FUNCTION record_project_status();
