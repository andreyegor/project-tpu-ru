CREATE EXTENSION IF NOT EXISTS vector;

ALTER TABLE projects
  ADD COLUMN tags_vector vector(312),
  ADD COLUMN text_vector vector(312),
  ADD COLUMN vectors_outdated BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE users
  ADD COLUMN tags_vector vector(312),
  ADD COLUMN text_vector vector(312),
  ADD COLUMN vectors_outdated BOOLEAN NOT NULL DEFAULT TRUE;
