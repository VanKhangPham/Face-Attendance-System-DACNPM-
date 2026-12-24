CREATE TABLE class_teachers (
    class_id BIGINT NOT NULL REFERENCES classes(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    PRIMARY KEY (class_id, user_id)
);
CREATE INDEX idx_class_teachers_user ON class_teachers(user_id);
-- Teachers keep the classes they have already opened attendance sessions for.
INSERT INTO class_teachers (class_id, user_id)
SELECT DISTINCT s.class_id, s.created_by
FROM attendance_sessions s JOIN users u ON u.id = s.created_by
WHERE u.role = 'TEACHER';
