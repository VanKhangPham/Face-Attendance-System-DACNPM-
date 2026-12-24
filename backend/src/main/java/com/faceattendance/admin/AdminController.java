package com.faceattendance.admin;

import com.faceattendance.attendance.AiClient;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** SecurityConfig limits /api/admin/** to ADMIN. */
@RestController @RequestMapping("/api/admin")
public class AdminController {
    private final SettingsStore settings;
    private final AuditLog audit;
    private final AiClient ai;
    public AdminController(SettingsStore settings, AuditLog audit, AiClient ai) {
        this.settings = settings; this.audit = audit; this.ai = ai;
    }
    @GetMapping("/settings") public SettingsStore.Settings settings() { return settings.get(); }
    @PutMapping("/settings")
    public SettingsStore.Settings save(@Valid @RequestBody SettingsStore.Settings input, @AuthenticationPrincipal Jwt jwt) {
        var old = settings.get();
        settings.save(input);
        audit.add(jwt.getSubject(), "SETTINGS_UPDATE", "Đi muộn sau: %d → %d phút; số khung hình xác nhận: %d → %d".formatted(
                old.defaultLateMinutes(), input.defaultLateMinutes(), old.confirmFrames(), input.confirmFrames()));
        return input;
    }
    @GetMapping("/ai-status") public AiClient.Health aiStatus() { return ai.health(); }
    @GetMapping("/audit-logs")
    public AuditLog.Page auditLogs(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String username, @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return audit.find(page, size, username, action, from, to);
    }
}
