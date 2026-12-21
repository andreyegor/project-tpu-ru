CREATE TABLE
    platforms (
        platform_id VARCHAR(16) PRIMARY KEY,
        name VARCHAR(64) NOT NULL,
        category VARCHAR(31) NOT NULL CHECK (
            category IN ('Repository', 'TaskTracker', 'OtherPlatforms')
        ),
        UNIQUE (name, category)
    );

CREATE INDEX idx_platforms_category ON platforms (category);

CREATE TABLE
    project_platform_links (
        project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
        platform_id VARCHAR(16) NOT NULL REFERENCES platforms (platform_id) ON DELETE RESTRICT,
        url VARCHAR(2047) NOT NULL,
        PRIMARY KEY (project_id, platform_id)
    );

CREATE INDEX idx_project_platform_links_platform_id ON project_platform_links (platform_id);
