package com.faceattendance.attendance;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Requires the same student in several consecutive frames before attendance is written.
 * Reduces one-off mismatches; it is not liveness detection. State is in memory: one backend instance.
 */
@Component
public class FrameConfirmation {
    static final Duration MAX_GAP = Duration.ofSeconds(6);
    private record Streak(String code, int count, Instant last) {}
    private final ConcurrentHashMap<String, Streak> streaks = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public FrameConfirmation() { this(Clock.systemUTC()); }
    FrameConfirmation(Clock clock) { this.clock = clock; }

    /** Returns how many consecutive frames from this camera have matched the student, capped at required. */
    public int matched(String camera, String code, int required) {
        Instant now = clock.instant();
        if (streaks.size() > 200) streaks.values().removeIf(item -> expired(item, now));
        return streaks.compute(camera, (key, old) -> old == null || !old.code().equals(code) || expired(old, now)
                ? new Streak(code, 1, now) : new Streak(code, Math.min(required, old.count() + 1), now)).count();
    }
    public void reset(String camera) { streaks.remove(camera); }
    private static boolean expired(Streak item, Instant now) { return item.last().plus(MAX_GAP).isBefore(now); }
}
