package com.faceattendance.auth;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

/** Decides which classes a teacher may use. Admins may use all classes. */
@Repository
public class ClassAccess {
    private final JdbcTemplate jdbc;
    private final UserStore users;
    public ClassAccess(JdbcTemplate jdbc, UserStore users) { this.jdbc = jdbc; this.users = users; }

    public record ClassTeacher(long id, String username) {}

    /** The user ID that results must be limited to, or null when the account is an admin. */
    public Long teacherScope(String username) {
        var account = users.find(username).filter(UserStore.Account::enabled)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return account.role().equals("ADMIN") ? null : account.id();
    }

    public void requireClass(long classId, String username) {
        Long teacher = teacherScope(username);
        if (teacher != null && !exists("SELECT EXISTS(SELECT 1 FROM class_teachers WHERE class_id = ? AND user_id = ?)",
                classId, teacher)) throw forbidden();
    }

    public void requireSession(long sessionId, String username) {
        Long teacher = teacherScope(username);
        if (teacher != null && !exists("SELECT EXISTS(SELECT 1 FROM attendance_sessions s JOIN class_teachers t "
                + "ON t.class_id = s.class_id WHERE s.id = ? AND t.user_id = ?)", sessionId, teacher)) throw forbidden();
    }

    public List<ClassTeacher> teachers(long classId) {
        return jdbc.query("SELECT u.id, u.username FROM class_teachers t JOIN users u ON u.id = t.user_id "
                + "WHERE t.class_id = ? ORDER BY u.username",
                (rs, row) -> new ClassTeacher(rs.getLong("id"), rs.getString("username")), classId);
    }

    public void assign(long classId, long userId) {
        if (!exists("SELECT EXISTS(SELECT 1 FROM users WHERE id = ? AND role = 'TEACHER')", userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy giảng viên");
        }
        if (!exists("SELECT EXISTS(SELECT 1 FROM classes WHERE id = ?)", classId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lớp học");
        }
        jdbc.update("INSERT INTO class_teachers (class_id, user_id) VALUES (?, ?) ON CONFLICT DO NOTHING", classId, userId);
    }

    public void unassign(long classId, long userId) {
        jdbc.update("DELETE FROM class_teachers WHERE class_id = ? AND user_id = ?", classId, userId);
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, args));
    }
    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không được phân công lớp này");
    }
}
