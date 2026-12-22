-- Deduplicate any existing pending rows per (user_id, role_id, application_type_id)
-- keeping the earliest application/invitation, then enforce uniqueness for active
-- (Pending) rows only so cancelled/rejected/closed rows can be re-submitted.
DO $$
DECLARE
    v_pending_status_id INT;
    v_cancelled_status_id INT;
BEGIN
    SELECT application_status_id
    INTO v_pending_status_id
    FROM project_role_applications_statuses_catalog
    WHERE application_status_name = 'Pending';

    SELECT application_status_id
    INTO v_cancelled_status_id
    FROM project_role_applications_statuses_catalog
    WHERE application_status_name = 'Cancelled';

    IF v_pending_status_id IS NULL OR v_cancelled_status_id IS NULL THEN
        RAISE EXCEPTION 'Required application statuses (Pending, Cancelled) not found in catalog';
    END IF;

    WITH ranked AS (
        SELECT
            application_id,
            ROW_NUMBER() OVER (
                PARTITION BY user_id, role_id, application_type_id
                ORDER BY created_at ASC, application_id ASC
            ) AS rn
        FROM project_role_applications
        WHERE application_status_id = v_pending_status_id
    )
    UPDATE project_role_applications a
    SET application_status_id = v_cancelled_status_id
    FROM ranked r
    WHERE a.application_id = r.application_id
      AND r.rn > 1;

    EXECUTE format(
        'CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_pending_application_per_role ' ||
        'ON project_role_applications (user_id, role_id, application_type_id) ' ||
        'WHERE application_status_id = %s',
        v_pending_status_id
    );
END $$;
