package com.faceattendance.attendance;

import java.time.Instant;
import com.faceattendance.auth.ClassAccess;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
public class ReportController {
    private final AttendanceStore store;

    private final ClassAccess access;

    public ReportController(AttendanceStore store, ClassAccess access) {
        this.store = store;
        this.access = access;
    }

    public record SessionBar(
            long sessionId,
            String title,
            String classCode,
            String className,
            Instant date,
            Instant closedAt,
            boolean closed,
            long presentCount,
            long lateCount,
            long absentCount,
            long pendingCount,
            long totalStudents,
            double rate
    ) {}

    public record ReportRecord(
            long id,
            long sessionId,
            String studentCode,
            String fullName,
            String classCode,
            String className,
            String sessionTitle,
            Instant recordedAt,
            String status,
            double cosine,
            String method
    ) {}

    /** A student of a closed session's class without an attendance record. */
    public record Absence(long sessionId, long studentId, String studentCode, String fullName,
                          String classCode, String className, String sessionTitle) {}

    public record AttendanceReport(
            long totalStudents,
            double avgPresent,
            long totalLate,
            long totalAbsent,
            long totalPending,
            long openSessions,
            long closedSessions,
            double presentRate,
            double lateRate,
            double absentRate,
            double pendingRate,
            List<SessionBar> sessionBars,
            List<ReportRecord> records,
            List<Absence> absences
    ) {}

    @GetMapping("/attendance")
    public AttendanceReport getAttendanceReport(
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (classId != null && classId > 0) access.requireClass(classId, jwt.getSubject());
        return store.getAttendanceReport(classId, from, to, access.teacherScope(jwt.getSubject()));
    }
}
