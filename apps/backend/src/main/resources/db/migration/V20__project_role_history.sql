-- Keep identifiers even after a role, its type or the entire project is deleted.
CREATE TABLE project_role_history (
    project_id VARCHAR(8) NOT NULL,
    role_id VARCHAR(16) NOT NULL,
    role_type_id VARCHAR(16) NOT NULL,
    min_places_count INT NOT NULL,
    places_count INT NOT NULL,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_to TIMESTAMPTZ,
    PRIMARY KEY (project_id, role_id, valid_from),
    CHECK (valid_to IS NULL OR valid_to > valid_from)
);

CREATE UNIQUE INDEX uq_project_role_history_current
    ON project_role_history (role_id) WHERE valid_to IS NULL;

-- Take a snapshot before enabling both triggers. Do not invent dates for archived plans.
LOCK TABLE projects, project_roles IN SHARE ROW EXCLUSIVE MODE;

INSERT INTO project_role_history
    (project_id, role_id, role_type_id, min_places_count, places_count, valid_from)
SELECT r.project_id, r.role_id, r.role_type_id, r.min_places_count, r.places_count, statement_timestamp()
FROM project_roles r JOIN projects p USING (project_id)
WHERE r.deleted_at IS NULL AND p.deleted_at IS NULL;

CREATE FUNCTION record_project_role_plan() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    changed_at TIMESTAMPTZ;
BEGIN
    IF TG_OP = 'UPDATE' AND NEW IS NOT DISTINCT FROM OLD THEN
        RETURN NULL;
    END IF;

    IF TG_OP <> 'DELETE' AND NEW.deleted_at IS NULL THEN
        -- Serialize changes with project deletion, including an insert of a new role.
        PERFORM 1 FROM projects WHERE project_id = NEW.project_id AND deleted_at IS NULL FOR SHARE;
        IF NOT FOUND THEN
            RAISE foreign_key_violation USING MESSAGE = 'Project not found';
        END IF;
    END IF;

    changed_at := coalesce(NEW.deleted_at, clock_timestamp());
    IF TG_OP <> 'INSERT' AND OLD.deleted_at IS NULL THEN
        UPDATE project_role_history
        SET valid_to = greatest(changed_at, valid_from + interval '1 microsecond')
        WHERE role_id = OLD.role_id AND valid_to IS NULL
        RETURNING valid_to INTO changed_at;
    END IF;

    IF TG_OP <> 'DELETE' AND NEW.deleted_at IS NULL THEN
        INSERT INTO project_role_history
            (project_id, role_id, role_type_id, min_places_count, places_count, valid_from)
        VALUES (NEW.project_id, NEW.role_id, NEW.role_type_id,
                NEW.min_places_count, NEW.places_count, changed_at);
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER project_role_plan_changed
AFTER INSERT OR UPDATE OF role_id, project_id, role_type_id, min_places_count, places_count, deleted_at
    OR DELETE ON project_roles
FOR EACH ROW EXECUTE FUNCTION record_project_role_plan();

-- Project deletion keeps role rows for related applications, but ends the active plan.
CREATE FUNCTION close_project_role_plan() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE project_role_history
    SET valid_to = greatest(NEW.deleted_at, valid_from + interval '1 microsecond')
    WHERE project_id = NEW.project_id AND valid_to IS NULL;
    RETURN NULL;
END;
$$;

CREATE TRIGGER project_role_plan_closed
AFTER UPDATE OF deleted_at ON projects
FOR EACH ROW WHEN (OLD.deleted_at IS NULL AND NEW.deleted_at IS NOT NULL)
EXECUTE FUNCTION close_project_role_plan();

CREATE FUNCTION project_role_plan_at(p_project_id VARCHAR, p_at TIMESTAMPTZ)
RETURNS TABLE (role_id VARCHAR, role_type_id VARCHAR, min_places_count INT, places_count INT)
LANGUAGE sql STABLE AS $$
    SELECT h.role_id, h.role_type_id, h.min_places_count, h.places_count
    FROM project_role_history h
    WHERE h.project_id = p_project_id
      AND h.valid_from <= p_at
      AND (h.valid_to IS NULL OR p_at < h.valid_to);
$$;
