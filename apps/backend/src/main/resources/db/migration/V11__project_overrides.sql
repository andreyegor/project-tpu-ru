CREATE TABLE project_overrides (
    project_id VARCHAR(8) PRIMARY KEY REFERENCES projects (project_id) ON DELETE CASCADE,
    allowed_until TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    admin_id INT NOT NULL REFERENCES users (user_id) ON DELETE RESTRICT
);
