CREATE TABLE
    project_custom_checkpoints (
        project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
        title VARCHAR(255) NOT NULL,
        deadline DATE NOT NULL,
        UNIQUE (project_id, title)
    );

CREATE INDEX idx_project_custom_checkpoints_project_id ON project_custom_checkpoints (project_id);
