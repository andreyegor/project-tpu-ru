CREATE TABLE
    courses_catalog (
        course_id SERIAL PRIMARY KEY,
        course_name VARCHAR(31) UNIQUE NOT NULL
    );

INSERT INTO
    courses_catalog (course_name)
VALUES
    ('1'),
    ('2'),
    ('3'),
    ('4'),
    ('5'),
    ('6'),
    ('1 магистратура'),
    ('2 магистратура');

CREATE TABLE
    schools_catalog (
        school_id SERIAL PRIMARY KEY,
        school_name VARCHAR(50) UNIQUE NOT NULL
    );

INSERT INTO
    schools_catalog (school_name)
VALUES
    ('ИШПР'),
    ('ИШЭ'),
    ('ИЯТШ'),
    ('ИШНКБ'),
    ('ИШИТР'),
    ('ИШНПТ'),
    ('БШ'),
    ('ИШФВП'),
    ('ИШХБМТ'),
    ('ПИШ'),
    ('ШОН');

CREATE TABLE
    user_roles_catalog (
        role_id SERIAL PRIMARY KEY,
        role_name VARCHAR(31) UNIQUE NOT NULL
    );

INSERT INTO
    user_roles_catalog (role_name)
VALUES
    ('Admin'),
    ('Curator'),
    ('Default'),
    ('Mentor'),
    ('Moderator'),
    ('Roop'),
    ('Student'),
    ('Teacher');

CREATE TABLE
    users (
        user_id INT PRIMARY KEY,
        email VARCHAR(255) NOT NULL,
        profile_picture VARCHAR(2047),
        is_custom_profile_picture BOOLEAN NOT NULL DEFAULT FALSE,
        first_name VARCHAR(255) NOT NULL,
        last_name VARCHAR(255) NOT NULL,
        patronym VARCHAR(255),
        bio VARCHAR(511) NOT NULL,
        excluded_capabilities TEXT[] NOT NULL DEFAULT '{}'::text[],
        messenger_telegram VARCHAR(255),
        messenger_vk VARCHAR(255),
        messenger_element VARCHAR(255),
        portfolio_link VARCHAR(2047),
        interests VARCHAR(500)
    );

CREATE TABLE
    project_role_types_catalog (
        role_type_id VARCHAR(16) PRIMARY KEY,
        name VARCHAR(64) UNIQUE NOT NULL
    );

ALTER TABLE skills
    ADD CONSTRAINT skills_role_type_id_fkey
    FOREIGN KEY (role_type_id) REFERENCES project_role_types_catalog (role_type_id) ON DELETE RESTRICT;

CREATE TABLE
    user_skills (
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        role_type_id VARCHAR(16) NOT NULL REFERENCES project_role_types_catalog (role_type_id) ON DELETE CASCADE,
        skill_id VARCHAR(16) NOT NULL REFERENCES skills (skill_id) ON DELETE CASCADE,
        PRIMARY KEY (user_id, role_type_id, skill_id)
    );
CREATE INDEX IF NOT EXISTS users_search_trgm_idx ON users USING GIN (
    lower(email || ' ' || first_name || ' ' || last_name) gin_trgm_ops
);

CREATE TABLE
    user_roles (
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        role_id INT NOT NULL REFERENCES user_roles_catalog (role_id) ON DELETE CASCADE,
        PRIMARY KEY (user_id, role_id)
    );

CREATE TABLE
    user_roles_schools (
        user_id INT NOT NULL,
        role_id INT NOT NULL,
        school_id INT NOT NULL REFERENCES schools_catalog (school_id),
        PRIMARY KEY (user_id, role_id, school_id),
        FOREIGN KEY (user_id, role_id) REFERENCES user_roles (user_id, role_id) ON DELETE CASCADE
    );

CREATE TABLE
    user_roles_projects (
        user_id INT NOT NULL,
        role_id INT NOT NULL,
        project_id VARCHAR(10) NOT NULL,
        PRIMARY KEY (user_id, role_id, project_id),
        FOREIGN KEY (user_id, role_id) REFERENCES user_roles (user_id, role_id) ON DELETE CASCADE
    );

CREATE TABLE
    user_student_details (
        user_id INT PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
        course_id INT NOT NULL REFERENCES courses_catalog (course_id),
        study_group VARCHAR(63) NOT NULL
    );

CREATE EXTENSION IF NOT EXISTS pg_cron;

CREATE TABLE
    sessions (
        session_id UUID PRIMARY KEY,
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        token_hash TEXT NOT NULL,
        issued_at TIMESTAMP NOT NULL,
        expires_at TIMESTAMP NOT NULL,
        is_revoked BOOLEAN NOT NULL DEFAULT FALSE
    );

SELECT
    cron.schedule (
        'cleanup_sessions',
        '0 3 * * *',
        $$
    DELETE FROM sessions
    WHERE (is_revoked = TRUE  AND expires_at < NOW() - INTERVAL '15 days')
       OR (is_revoked = FALSE AND expires_at < NOW() - INTERVAL '30 days');
    $$
    );

CREATE TABLE
    oauth_sessions (
        session_id UUID PRIMARY KEY,
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
        encrypted_token TEXT NOT NULL,
        issued_at TIMESTAMP NOT NULL,
        expires_at TIMESTAMP NOT NULL,
        is_revoked BOOLEAN NOT NULL DEFAULT FALSE
    );

SELECT
    cron.schedule (
        'cleanup_oauth_sessions',
        '0 3 * * *',
        $$
    DELETE FROM oauth_sessions
    WHERE (is_revoked = TRUE  AND expires_at < NOW() - INTERVAL '7 days')
       OR (is_revoked = FALSE AND expires_at < NOW() - INTERVAL '14 days');
    $$
    );