CREATE TABLE
    project_partners (
        partner_id VARCHAR(8) PRIMARY KEY,
        name VARCHAR(128) NOT NULL,
        profile_picture_link VARCHAR(2047)
    );

CREATE TABLE
    checkpoints (
        checkpoints_id VARCHAR(16) PRIMARY KEY,
        name VARCHAR(255) NOT NULL
    );

CREATE TABLE
    checkpoint_items (
        id SERIAL PRIMARY KEY,
        checkpoints_id VARCHAR(16) NOT NULL REFERENCES checkpoints (checkpoints_id) ON DELETE CASCADE,
        title VARCHAR(255) NOT NULL,
        deadline DATE NOT NULL,
        UNIQUE (checkpoints_id, title)
    );

CREATE INDEX idx_checkpoint_items_checkpoints_id ON checkpoint_items (checkpoints_id);

CREATE INDEX idx_checkpoint_items_deadline ON checkpoint_items (deadline);

CREATE TABLE
    tag_groups (
        group_id VARCHAR(16) PRIMARY KEY,
        group_name VARCHAR(64) UNIQUE NOT NULL
    );

CREATE TABLE
    tags (
        tag_id VARCHAR(16) PRIMARY KEY,
        tag_name VARCHAR(64) UNIQUE NOT NULL,
        group_id VARCHAR(16) NOT NULL REFERENCES tag_groups (group_id) ON DELETE RESTRICT
    );

CREATE TABLE
    project_types_catalog (
        type_id SERIAL PRIMARY KEY,
        type_name VARCHAR(31) UNIQUE NOT NULL
    );

INSERT INTO
    project_types_catalog (type_name)
VALUES
    ('Study'),
    ('Case'),
    ('Real');

CREATE TABLE
    project_statuses_catalog (
        status_id SERIAL PRIMARY KEY,
        status_name VARCHAR(31) UNIQUE NOT NULL
    );

INSERT INTO
    project_statuses_catalog (status_name)
VALUES
    ('Pending'),
    ('Recruiting'),
    ('RecruitmentCompleted'),
    ('InProgress'),
    ('Completed'),
    ('NotImplemented'),
    ('Rejected'),
    ('NeedsRework');

CREATE TABLE
    projects (
        project_id VARCHAR(8) PRIMARY KEY,
        title VARCHAR(100) NOT NULL,
        description VARCHAR(500) NOT NULL,
        type_id INT NOT NULL REFERENCES project_types_catalog (type_id) ON DELETE RESTRICT,
        status_id INT NOT NULL REFERENCES project_statuses_catalog (status_id) ON DELETE RESTRICT,
        checkpoint_id VARCHAR(16) NOT NULL REFERENCES checkpoints (checkpoints_id) ON DELETE RESTRICT,
        owner_id INT NOT NULL REFERENCES users (user_id) ON DELETE RESTRICT,
        real_partner_id VARCHAR(16) REFERENCES project_partners (partner_id) ON DELETE RESTRICT,
        user_partner_id INT REFERENCES users (user_id) ON DELETE RESTRICT,
        primary_tag_id VARCHAR(16) NOT NULL REFERENCES tags (tag_id) ON DELETE RESTRICT,
        is_promoted BOOLEAN NOT NULL DEFAULT FALSE,
        CHECK (
            (real_partner_id IS NOT NULL)::int + (user_partner_id IS NOT NULL)::int = 1
        ),
        created_at TIMESTAMP WITH TIME ZONE NOT NULL,
        edited_at TIMESTAMP WITH TIME ZONE,
        approved_at TIMESTAMP WITH TIME ZONE
    );

CREATE TABLE
    study_project_details (
        project_id VARCHAR(8) PRIMARY KEY REFERENCES projects (project_id) ON DELETE CASCADE,
        prerequisites VARCHAR(600) NOT NULL,
        project_goal VARCHAR(500) NOT NULL,
        key_functionality VARCHAR(300) [] NOT NULL
    );

CREATE TABLE
    case_project_details (
        project_id VARCHAR(8) PRIMARY KEY REFERENCES projects (project_id) ON DELETE CASCADE,
        prerequisites VARCHAR(600) NOT NULL,
        project_goal VARCHAR(500) NOT NULL,
        functional VARCHAR(600) [] NOT NULL,
        problem_statement VARCHAR(1500) NOT NULL
    );

CREATE TABLE
    real_project_details (
        project_id VARCHAR(8) PRIMARY KEY REFERENCES projects (project_id) ON DELETE CASCADE,
        product_vision VARCHAR(500) NOT NULL,
        project_goal VARCHAR(500) NOT NULL,
        business_goal VARCHAR(600) NOT NULL,
        functional VARCHAR(600) [] NOT NULL,
        non_functional VARCHAR(500) [] NOT NULL,
        business_metrics VARCHAR(200) [] NOT NULL,
        project_plan VARCHAR(400) [] NOT NULL
    );

CREATE TABLE
    project_audiences (
        project_id VARCHAR(8) REFERENCES projects (project_id) ON DELETE CASCADE,
        segment_number INT CHECK (segment_number IN (1, 2, 3)),
        title VARCHAR(70) NOT NULL,
        min_age INT,
        max_age INT,
        description VARCHAR(200) NOT NULL,
        PRIMARY KEY (project_id, segment_number)
    );

CREATE TABLE
    project_roles (
        role_id VARCHAR(16) PRIMARY KEY,
        project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
        places_count INT NOT NULL,
        min_places_count INT NOT NULL,
        role_type_id VARCHAR(16) NOT NULL REFERENCES project_role_types_catalog (role_type_id) ON DELETE RESTRICT
    );

CREATE TABLE
    project_role_places (
        role_id VARCHAR(16) NOT NULL REFERENCES project_roles (role_id) ON DELETE CASCADE,
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        joined_at TIMESTAMP WITH TIME ZONE NOT NULL,
        PRIMARY KEY (role_id, user_id)
    );

CREATE TABLE
    project_role_skills (
        role_id VARCHAR(16) NOT NULL REFERENCES project_roles (role_id) ON DELETE CASCADE,
        skill_id VARCHAR(16) NOT NULL REFERENCES skills (skill_id) ON DELETE CASCADE,
        PRIMARY KEY (role_id, skill_id)
    );

CREATE TABLE
    project_tags (
        project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
        tag_id VARCHAR(16) NOT NULL REFERENCES tags (tag_id) ON DELETE CASCADE,
        PRIMARY KEY (project_id, tag_id)
    );
CREATE TABLE
    project_drafts (
        user_id INT PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
        data JSONB NOT NULL,
        updated_at TIMESTAMP WITH TIME ZONE NOT NULL
    );