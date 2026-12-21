CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE
    skills (
        skill_id VARCHAR(16) PRIMARY KEY,
        skill_name VARCHAR(127) NOT NULL,
        role_type_id VARCHAR(16) NOT NULL
    );

CREATE INDEX IF NOT EXISTS skills_search_trgm_idx ON skills USING GIN (lower(skill_id || ' ' || skill_name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS skills_role_type_idx ON skills (role_type_id);
