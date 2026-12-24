package com.faceattendance.attendance;

import com.faceattendance.admin.AuditLog;
import com.faceattendance.admin.SettingsStore;
import com.faceattendance.auth.ClassAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/attendance-sessions")
public class AttendanceController {
    private final AttendanceStore store;
    private final AttendanceService service;
    private final ClassAccess access;
    private final AuditLog audit;
    private final SettingsStore settings;
    public AttendanceController(AttendanceStore store, AttendanceService service, ClassAccess access,
                                AuditLog audit, SettingsStore settings) {
        this.audit = audit; this.settings = settings;
        this.store = store; this.service = service; this.access = access;
    }
    /** Omit lateAfterMinutes to use the system setting. */
    public record Create(@Positive long classId, @NotBlank @Size(max = 150) String title,
                         @Min(0) @Max(180) Integer lateAfterMinutes) {}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public AttendanceStore.Session create(@Valid @RequestBody Create input, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(input.classId(), jwt.getSubject());
        int late = input.lateAfterMinutes() == null ? settings.get().defaultLateMinutes() : input.lateAfterMinutes();
        var session = store.create(input.classId(), input.title(), late, jwt.getSubject());
        audit.add(jwt.getSubject(), "SESSION_CREATE", store.describe(session.id()));
        return session;
    }
    @GetMapping public AttendanceStore.Page<AttendanceStore.Session> list(
            @RequestParam(required = false) Long classId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @AuthenticationPrincipal Jwt jwt) {
        if (classId != null && classId > 0) {
            access.requireClass(classId, jwt.getSubject());
            return store.sessions(classId, page, size);
        }
        return store.allSessions(page, size, access.teacherScope(jwt.getSubject()));
    }
    @GetMapping("/{id}") public AttendanceStore.Session get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        return store.get(id);
    }
    @PostMapping("/{id}/close") public AttendanceStore.Session close(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        var session = store.close(id);
        audit.add(jwt.getSubject(), "SESSION_CLOSE", store.describe(id));
        return session;
    }
    @PostMapping("/{id}/reopen") public AttendanceStore.Session reopen(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        var session = store.reopen(id);
        audit.add(jwt.getSubject(), "SESSION_REOPEN", store.describe(id));
        return session;
    }
    /** Omit status to classify by the session's late threshold; send it to correct a record. */
    public record ManualRecordInput(@NotBlank String studentCode, @Pattern(regexp = "PRESENT|LATE") String status) {}
    @PostMapping("/{id}/manual-record")
    public AttendanceStore.Outcome manualRecord(@PathVariable long id, @Valid @RequestBody ManualRecordInput input,
            @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        var outcome = store.manualRecord(id, input.studentCode().strip(), input.status());
        if (outcome.record() != null) {
            audit.add(jwt.getSubject(), "ATTENDANCE_MANUAL", outcome.record().studentCode() + " → "
                    + (outcome.record().status().equals("LATE") ? "Đi muộn" : "Có mặt") + ", " + store.describe(id));
        }
        return outcome;
    }
    @GetMapping("/{id}/records") public AttendanceStore.Page<AttendanceStore.Record> records(@PathVariable long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        return store.records(id, page, size);
    }
    @DeleteMapping("/{id}/records/{studentId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRecord(@PathVariable long id, @PathVariable long studentId, @AuthenticationPrincipal Jwt jwt) {
        access.requireSession(id, jwt.getSubject());
        String code = store.deleteRecord(id, studentId);
        audit.add(jwt.getSubject(), "ATTENDANCE_UNDO", code + ", " + store.describe(id));
    }
    @PostMapping("/{id}/recognize")
    public AttendanceStore.Outcome recognize(@PathVariable long id, HttpServletRequest request,
            @RequestHeader(value = "X-Camera-Id", required = false) String cameraId,
            @AuthenticationPrincipal Jwt jwt) throws IOException {
        access.requireSession(id, jwt.getSubject());
        String type = request.getContentType() == null ? "" : request.getContentType().split(";")[0].strip().toLowerCase(Locale.ROOT);
        if (!type.equals("image/jpeg") && !type.equals("image/png")) throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Send raw JPEG/PNG bytes");
        int max = 5 * 1024 * 1024;
        if (request.getContentLengthLong() > max) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        byte[] image = request.getInputStream().readNBytes(max + 1);
        if (image.length > max) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        if (image.length == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty image");
        String camera = cameraId != null && cameraId.matches("[A-Za-z0-9-]{1,64}") ? cameraId : "default";
        return service.recognize(id, image, type, jwt.getSubject() + "|" + camera);
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> conflict() {
        return ResponseEntity.status(409).body(Map.of("error", "An open session or referenced record already exists"));
    }
}
