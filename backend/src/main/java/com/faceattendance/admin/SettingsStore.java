package com.faceattendance.admin;

import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SettingsStore {
    private final JdbcTemplate jdbc;
    public SettingsStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** confirmFrames: consecutive matching frames needed before camera attendance is written. */
    public record Settings(@NotNull @Min(0) @Max(180) Integer defaultLateMinutes,
                           @NotNull @Min(1) @Max(10) Integer confirmFrames) {}

    public Settings get() {
        return jdbc.queryForObject("SELECT default_late_minutes, confirm_frames FROM app_settings",
                (rs, row) -> new Settings(rs.getInt(1), rs.getInt(2)));
    }
    public void save(Settings input) {
        jdbc.update("UPDATE app_settings SET default_late_minutes = ?, confirm_frames = ?",
                input.defaultLateMinutes(), input.confirmFrames());
    }
}
