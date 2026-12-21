CREATE TABLE
    project_role_application_types_catalog (
        application_type_id SERIAL PRIMARY KEY,
        application_type_name VARCHAR(15) UNIQUE NOT NULL
    );

INSERT INTO
    project_role_application_types_catalog (application_type_name)
VALUES
    ('Application'),
    ('Invitation');

ALTER TABLE project_role_applications
    ADD COLUMN application_type_id INT NOT NULL
        REFERENCES project_role_application_types_catalog (application_type_id) ON DELETE RESTRICT;
