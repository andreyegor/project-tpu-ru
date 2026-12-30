-- Existing assignments have no known grant time. Only future inserts get a timestamp.
ALTER TABLE user_roles ADD COLUMN assigned_at TIMESTAMPTZ;
ALTER TABLE user_roles ALTER COLUMN assigned_at SET DEFAULT statement_timestamp();
