package com.faceattendance.attendance;
import com.faceattendance.admin.SettingsStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AttendanceServiceTest {
    AttendanceStore store = mock(AttendanceStore.class);
    AiClient ai = mock(AiClient.class);
    SettingsStore settings = mock(SettingsStore.class);
    AttendanceService service = new AttendanceService(store, ai, new FrameConfirmation(), settings);
    @BeforeEach void setup() { when(settings.get()).thenReturn(new SettingsStore.Settings(15, 3)); }
    byte[] image = new byte[]{1};
    @Test void unknownNeverWritesAttendance() {
        when(ai.recognize(image, "image/jpeg")).thenReturn(new AiClient.Result("unknown", null, 0.2, 1, 0.5, false));
        assertFalse(service.recognize(1, image, "image/jpeg", "cam").attendanceRecorded());
        verify(store, never()).record(anyLong(), anyString(), anyDouble());
    }
    @Test void closedSessionNeverCallsAi() {
        when(store.requireOpen(1)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        assertThrows(ResponseStatusException.class, () -> service.recognize(1, image, "image/jpeg", "cam"));
        verifyNoInteractions(ai);
    }
    @Test void matchedStudentMustBeCheckedByTransactionalStore() {
        when(ai.recognize(image, "image/jpeg")).thenReturn(new AiClient.Result("matched", "SV001", 0.88, 1, 0.5, false));
        var expected = new AttendanceStore.Outcome("student_not_in_class", false, null, 0.88, true);
        when(store.record(1, "SV001", 0.88)).thenReturn(expected);
        for (int frame = 1; frame <= 2; frame++) {
            var pending = service.recognize(1, image, "image/jpeg", "cam");
            assertEquals("confirming", pending.status());
            assertEquals(frame, pending.confirmedFrames());
        }
        verify(store, never()).record(anyLong(), anyString(), anyDouble());
        assertEquals(expected, service.recognize(1, image, "image/jpeg", "cam"));
    }
    @Test void interruptedStreakStartsOver() {
        var a = new AiClient.Result("matched", "SV001", 0.88, 1, 0.5, false);
        var b = new AiClient.Result("matched", "SV002", 0.88, 1, 0.5, false);
        var none = new AiClient.Result("no_face", null, null, 0, 0.5, false);
        when(ai.recognize(image, "image/jpeg")).thenReturn(a, a, none, a, a, b, a, a);
        for (int i = 0; i < 8; i++) service.recognize(1, image, "image/jpeg", "cam");
        verify(store, never()).record(anyLong(), anyString(), anyDouble());
    }
    @Test void camerasAndSessionsAreIndependentAndOldFramesExpire() {
        var now = new java.util.concurrent.atomic.AtomicReference<>(java.time.Instant.EPOCH);
        var clock = mock(java.time.Clock.class);
        when(clock.instant()).thenAnswer(call -> now.get());
        var frames = new FrameConfirmation(clock);
        assertEquals(1, frames.matched("a", "SV001", 3));
        assertEquals(1, frames.matched("b", "SV001", 3));
        assertEquals(2, frames.matched("a", "SV001", 3));
        now.set(now.get().plusSeconds(7));
        assertEquals(1, frames.matched("a", "SV001", 3));
    }
    @Test void aiFailureAndMalformedMatchNeverWrite() {
        when(ai.recognize(image, "image/jpeg")).thenThrow(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT));
        assertThrows(ResponseStatusException.class, () -> service.recognize(1, image, "image/jpeg", "cam"));
        doReturn(new AiClient.Result("matched", "SV001", 0.2, 2, 0.5, false)).when(ai).recognize(image, "image/jpeg");
        assertThrows(ResponseStatusException.class, () -> service.recognize(1, image, "image/jpeg", "cam"));
        verify(store, never()).record(anyLong(), anyString(), anyDouble());
    }
}
