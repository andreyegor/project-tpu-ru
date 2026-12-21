-- V2 stored wall-clock times in the writer connection's time zone.
-- Run this upgrade with the same TimeZone used by the previous application.
ALTER TABLE sessions
    ALTER COLUMN issued_at TYPE TIMESTAMPTZ USING issued_at AT TIME ZONE current_setting('TimeZone'),
    ALTER COLUMN expires_at TYPE TIMESTAMPTZ USING expires_at AT TIME ZONE current_setting('TimeZone');

ALTER TABLE oauth_sessions
    ALTER COLUMN issued_at TYPE TIMESTAMPTZ USING issued_at AT TIME ZONE current_setting('TimeZone'),
    ALTER COLUMN expires_at TYPE TIMESTAMPTZ USING expires_at AT TIME ZONE current_setting('TimeZone');
