ALTER TABLE project_role_applications
    ADD COLUMN decided_at TIMESTAMP WITH TIME ZONE;

COMMENT ON COLUMN project_role_applications.decided_at IS
    'First transition from Pending. NULL for pending applications and unknown historical decisions.';
