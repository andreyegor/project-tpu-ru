CREATE TABLE
    project_role_applications_statuses_catalog (
        application_status_id SERIAL PRIMARY KEY,
        application_status_name VARCHAR(31) UNIQUE NOT NULL
    );

INSERT INTO
    project_role_applications_statuses_catalog (application_status_name)
VALUES
    ('Pending'),
    ('Approved'),
    ('Rejected'),
    ('Closed'),
    ('Cancelled');

CREATE TABLE
    project_role_applications (
        application_id VARCHAR(16) PRIMARY KEY,
        role_id VARCHAR(16) NOT NULL REFERENCES project_roles (role_id) ON DELETE CASCADE,
        user_id INT NOT NULL REFERENCES users (user_id) ON DELETE RESTRICT,
        application_status_id INT NOT NULL REFERENCES project_role_applications_statuses_catalog (application_status_id) ON DELETE RESTRICT,
        created_at TIMESTAMP WITH TIME ZONE NOT NULL
    );