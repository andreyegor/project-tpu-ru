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

-- Block writes until both the initial snapshot and the trigger are in place.
LOCK TABLE project_roles IN SHARE ROW EXCLUSIVE MODE;

INSERT INTO project_role_history
    (project_id, role_id, role_type_id, min_places_count, places_count, valid_from)
SELECT project_id, role_id, role_type_id, min_places_count, places_count, statement_timestamp()
FROM project_roles;

CREATE FUNCTION record_project_role_plan() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    changed_at TIMESTAMPTZ := clock_timestamp();
BEGIN
    IF TG_OP = 'UPDATE' AND NEW IS NOT DISTINCT FROM OLD THEN
        RETURN NULL;
    END IF;

    IF TG_OP <> 'INSERT' THEN
        UPDATE project_role_history
        SET valid_to = greatest(changed_at, valid_from + interval '1 microsecond')
        WHERE role_id = OLD.role_id AND valid_to IS NULL
        RETURNING valid_to INTO STRICT changed_at;
    END IF;

    IF TG_OP <> 'DELETE' THEN
        INSERT INTO project_role_history
            (project_id, role_id, role_type_id, min_places_count, places_count, valid_from)
        VALUES (NEW.project_id, NEW.role_id, NEW.role_type_id,
                NEW.min_places_count, NEW.places_count, changed_at);
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER project_role_plan_changed
AFTER INSERT OR UPDATE OR DELETE ON project_roles
FOR EACH ROW EXECUTE FUNCTION record_project_role_plan();

CREATE FUNCTION project_role_plan_at(p_project_id VARCHAR, p_at TIMESTAMPTZ)
RETURNS TABLE (role_id VARCHAR, role_type_id VARCHAR, min_places_count INT, places_count INT)
LANGUAGE sql STABLE AS $$
    SELECT h.role_id, h.role_type_id, h.min_places_count, h.places_count
    FROM project_role_history h
    WHERE h.project_id = p_project_id
      AND h.valid_from <= p_at
      AND (h.valid_to IS NULL OR p_at < h.valid_to);
$$;
