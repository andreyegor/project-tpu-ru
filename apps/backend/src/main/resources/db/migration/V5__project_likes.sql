CREATE TABLE
    project_likes (
        project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        liked_at TIMESTAMP WITH TIME ZONE NOT NULL,
        PRIMARY KEY (project_id, user_id)
    );

CREATE INDEX idx_project_likes_user_id ON project_likes (user_id);
