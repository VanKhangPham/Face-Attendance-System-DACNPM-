package com.faceattendance.admin;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

/** History of user actions. Camera recognitions are not logged here: attendance_records already holds them. */
@Repository
public class AuditLog {
    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);
    private final JdbcTemplate jdbc;
    public AuditLog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Entry(long id, Instant createdAt, String username, String action, String detail) {}
    public record Page(List<Entry> items, int page, int size, long totalElements) {}

    /** Call after the action succeeded. A logging failure must not turn a completed action into an error. */
    public void add(String username, String action, String detail) {
        try {
            jdbc.update("INSERT INTO audit_logs (username, action, detail) VALUES (?, ?, ?)", username, action,
                    detail.length() > 500 ? detail.substring(0, 500) : detail);
        } catch (DataAccessException error) {
            log.warn("Could not write audit entry {}", action, error);
        }
    }

    public Page find(int page, int size, String username, String action, LocalDate from, LocalDate to) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size");
        }
        var where = new StringBuilder(" WHERE TRUE");
        List<Object> args = new ArrayList<>();
        if (username != null && !username.isBlank()) {
            where.append(" AND position(lower(?) in username) > 0");
            args.add(username.strip());
        }
        if (action != null && !action.isBlank()) { where.append(" AND action = ?"); args.add(action); }
        ZoneId zone = ZoneId.systemDefault();
        if (from != null) {
            where.append(" AND created_at >= ?");
            args.add(Timestamp.from(from.atStartOfDay(zone).toInstant()));
        }
        if (to != null) {
            where.append(" AND created_at < ?");
            args.add(Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()));
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM audit_logs" + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        var items = jdbc.query("SELECT * FROM audit_logs" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new Entry(rs.getLong("id"), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("username"), rs.getString("action"), rs.getString("detail")), args.toArray());
        return new Page(items, page, size, total == null ? 0 : total);
    }
}
