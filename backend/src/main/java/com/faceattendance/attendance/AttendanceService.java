package com.faceattendance.attendance;
import com.faceattendance.admin.SettingsStore;
import org.springframework.stereotype.Service;

@Service
public class AttendanceService {
    private final AttendanceStore store;
    private final AiClient ai;
    private final FrameConfirmation frames;
    private final SettingsStore settings;
    public AttendanceService(AttendanceStore store, AiClient ai, FrameConfirmation frames, SettingsStore settings) {
        this.store = store; this.ai = ai; this.frames = frames; this.settings = settings;
    }
    /** @param camera identifies one capture source, so parallel cameras do not break each other's streak. */
    public AttendanceStore.Outcome recognize(long sessionId, byte[] image, String contentType, String camera) {
        String streak = sessionId + "|" + camera;
        store.requireOpen(sessionId);
        var result = ai.recognize(image, contentType);
        AiClient.validate(result);
        // No database transaction or session lock is held while calling the AI service.
        if (!result.status().equals("matched")) {
            frames.reset(streak);
            store.requireOpen(sessionId);
            return new AttendanceStore.Outcome(result.status(), false, null, result.cosine(), true);
        }
        int required = settings.get().confirmFrames();
        int confirmed = frames.matched(streak, result.studentCode(), required);
        if (confirmed < required) {
            store.requireOpen(sessionId);
            return new AttendanceStore.Outcome("confirming", false, null, result.cosine(), true,
                    confirmed, required);
        }
        return store.record(sessionId, result.studentCode(), result.cosine());
    }
}
