-- Exactly one row: the primary key can only be TRUE.
CREATE TABLE app_settings (
    id BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (id),
    default_late_minutes INTEGER NOT NULL DEFAULT 15 CHECK (default_late_minutes BETWEEN 0 AND 180),
    confirm_frames INTEGER NOT NULL DEFAULT 3 CHECK (confirm_frames BETWEEN 1 AND 10)
);
INSERT INTO app_settings DEFAULT VALUES;
-- Names are copied as text so history survives changes to users, students and classes.
CREATE TABLE audit_logs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    username VARCHAR(50) NOT NULL,
    action VARCHAR(40) NOT NULL,
    detail VARCHAR(500) NOT NULL DEFAULT ''
);
