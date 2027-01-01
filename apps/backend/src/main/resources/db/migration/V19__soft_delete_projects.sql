ALTER TABLE projects ADD COLUMN deleted_at TIMESTAMPTZ;

CREATE VIEW active_projects AS
SELECT * FROM projects WHERE deleted_at IS NULL;

CREATE VIEW active_project_applications AS
SELECT a.*
FROM project_role_applications a
JOIN project_roles r USING (role_id)
JOIN active_projects p USING (project_id);

CREATE VIEW active_project_proposals AS
SELECT u.*
FROM project_update_proposals u
JOIN active_projects p USING (project_id);

-- A request may have passed its service checks before a concurrent deletion.
-- Keep the project active until the dependent write commits. SQLSTATE 23503
-- is mapped to RepositoryError.NotFound and aborts the entire transaction.
CREATE FUNCTION require_active_project() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    pid projects.project_id%TYPE;
BEGIN
    IF TG_TABLE_NAME = 'project_role_applications' THEN
        SELECT project_id INTO pid FROM project_roles WHERE role_id = NEW.role_id;
    ELSIF TG_OP = 'DELETE' THEN
        pid := OLD.project_id;
    ELSE
        pid := NEW.project_id;
    END IF;

    PERFORM 1 FROM active_projects WHERE project_id = pid FOR SHARE;
    IF NOT FOUND THEN
        RAISE foreign_key_violation USING MESSAGE = 'Project not found';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER check_application_project BEFORE INSERT OR UPDATE ON project_role_applications
    FOR EACH ROW EXECUTE FUNCTION require_active_project();
CREATE TRIGGER check_hours_project BEFORE INSERT OR UPDATE ON sprint_student_hours
    FOR EACH ROW EXECUTE FUNCTION require_active_project();
CREATE TRIGGER check_override_project BEFORE INSERT OR UPDATE ON project_overrides
    FOR EACH ROW EXECUTE FUNCTION require_active_project();
CREATE TRIGGER check_like_project BEFORE INSERT OR DELETE ON project_likes
    FOR EACH ROW EXECUTE FUNCTION require_active_project();
CREATE TRIGGER check_proposal_project BEFORE INSERT OR UPDATE OR DELETE ON project_update_proposals
    FOR EACH ROW EXECUTE FUNCTION require_active_project();

-- Preserve seats for past reports, but never count a deleted project as current
-- participation. Archiving a project is not a student's exclusion.
CREATE FUNCTION close_archived_project_team() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE project_team_periods
    SET left_at = NEW.deleted_at
    WHERE project_id = NEW.project_id AND left_at IS NULL;
    RETURN NULL;
END;
$$;

CREATE TRIGGER project_team_archived
AFTER UPDATE OF deleted_at ON projects
FOR EACH ROW WHEN (OLD.deleted_at IS NULL AND NEW.deleted_at IS NOT NULL)
EXECUTE FUNCTION close_archived_project_team();
